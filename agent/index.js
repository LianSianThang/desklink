'use strict';

const fs = require('fs');
const os = require('os');
const path = require('path');
const readline = require('readline');
const { spawn, execFile } = require('child_process');
const WebSocket = require('ws');

const { buildHelper, helperPath } = require('./windows/build');
const { CaptureClient, InputClient, delay } = require('./lib/helper');
const { buildAppCatalog, publicCatalog } = require('./lib/apps');

const VERSION = '1.0.0';
const CONFIG_PATH = path.join(__dirname, 'config.json');

const VK = {
  CTRL: 17,
  ALT: 18,
  SHIFT: 16,
  WIN: 91
};

function log(...args) {
  const stamp = new Date().toLocaleTimeString([], { hour12: false });
  console.log(`[${stamp}]`, ...args);
}

function error(...args) {
  const stamp = new Date().toLocaleTimeString([], { hour12: false });
  console.error(`[${stamp}]`, ...args);
}

function formatAddress(address) {
  const digits = String(address || '').replace(/\D/g, '');
  if (digits.length !== 9) return digits;
  return `${digits.slice(0, 3)} ${digits.slice(3, 6)} ${digits.slice(6)}`;
}

function printHelp() {
  console.log(`
DeskLink PC agent v${VERSION}

Usage:
  node agent/index.js register [options]     Register this PC with a DeskLink server
  node agent/index.js [options]              Run the agent

Register options:
  --server <url>        Server URL (default: http://localhost:8080)
  --admin-key <key>     Admin key from data/server.json
  --password <text>     Password your phone will use (min 8 chars)
  --name <text>         Display name for this PC (default: hostname)
  --no-approval         Auto-approve connections (unattended PC)
  --force               Overwrite an existing agent/config.json
  --config <path>       Config path (default: agent/config.json)

Run options:
  --config <path>       Config path (default: agent/config.json)
  --no-approval         Override approval mode for this run
  --dry-run             Capture screen, but suppress input and system commands
  --help

Environment:
  DESKLINK_ADMIN_KEY    Alternative to --admin-key
  DESKLINK_PASSWORD     Alternative to --password
  AUTO_ACCEPT=1         Auto-approve requests when running non-interactively
  DRY_RUN=1             Same as --dry-run
`);
}

function parseArgs(argv) {
  const flags = { _: [] };
  const booleanFlags = new Set(['no-approval', 'dry-run', 'force', 'help']);
  for (let i = 0; i < argv.length; i += 1) {
    const token = argv[i];
    if (!token.startsWith('--')) {
      flags._.push(token);
      continue;
    }
    const name = token.slice(2);
    if (booleanFlags.has(name)) {
      flags[name] = true;
      continue;
    }
    const value = argv[i + 1];
    if (value === undefined || value.startsWith('--')) {
      throw new Error(`Missing value for --${name}`);
    }
    flags[name] = value;
    i += 1;
  }
  return flags;
}

function normalizeServerUrl(value) {
  const url = new URL(value);
  if (url.protocol !== 'http:' && url.protocol !== 'https:') {
    throw new Error('Server URL must start with http:// or https://');
  }
  return url.toString().replace(/\/+$/, '');
}

function askHidden(question) {
  return new Promise((resolve, reject) => {
    if (!process.stdin.isTTY) {
      reject(new Error('No interactive terminal available for the hidden prompt. Use the flag or environment variable instead.'));
      return;
    }
    const stdin = process.stdin;
    const stdout = process.stdout;
    stdout.write(question);
    let value = '';
    const wasRaw = stdin.isRaw;
    stdin.setRawMode(true);
    stdin.resume();
    stdin.setEncoding('utf8');

    function cleanup() {
      stdin.off('data', onData);
      stdin.setRawMode(Boolean(wasRaw));
      stdin.pause();
    }

    function onData(chunk) {
      for (const char of chunk) {
        if (char === '\r' || char === '\n') {
          cleanup();
          stdout.write('\n');
          resolve(value);
          return;
        }
        if (char === '\u0003') {
          cleanup();
          stdout.write('\n');
          process.exit(130);
        }
        if (char === '\u007f' || char === '\b') {
          if (value.length) {
            value = value.slice(0, -1);
            stdout.write('\b \b');
          }
          continue;
        }
        value += char;
        stdout.write('*');
      }
    }

    stdin.on('data', onData);
  });
}

async function readJsonResponse(response) {
  const text = await response.text();
  let body = null;
  try {
    body = text ? JSON.parse(text) : null;
  } catch {
    body = null;
  }
  if (!response.ok) {
    const message = body && body.error && body.error.message ? body.error.message : `Server returned HTTP ${response.status}`;
    throw new Error(message);
  }
  return body;
}

async function register(flags) {
  const configPath = flags.config ? path.resolve(flags.config) : CONFIG_PATH;
  if (fs.existsSync(configPath) && !flags.force) {
    throw new Error(`${configPath} already exists. Use --force to overwrite it.`);
  }

  const serverUrl = normalizeServerUrl(
    flags.server || process.env.DESKLINK_SERVER || 'http://localhost:8080'
  );
  const adminKey =
    flags['admin-key'] ||
    process.env.DESKLINK_ADMIN_KEY ||
    (await askHidden('Admin key (data/server.json): '));
  const password =
    flags.password ||
    process.env.DESKLINK_PASSWORD ||
    (await askHidden('New control password (min 8 characters): '));
  const name = flags.name || os.hostname();

  if (!adminKey) throw new Error('An admin key is required.');
  if (typeof password !== 'string' || password.length < 8) {
    throw new Error('The control password must be at least 8 characters.');
  }

  console.log(`[register] Registering "${name}" with ${serverUrl} ...`);
  const response = await fetch(`${serverUrl}/api/agents`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${adminKey}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify({
      name,
      password,
      requireApproval: !flags['no-approval']
    })
  });
  const body = await readJsonResponse(response);

  const config = {
    serverUrl,
    agentId: body.agent.id,
    address: body.agent.address,
    agentKey: body.agentKey,
    requireApproval: body.agent.requireApproval,
    dryRun: false,
    allowAnyApp: false,
    capture: {
      maxWidth: 1280,
      quality: 55,
      fps: 15,
      monitor: 0
    },
    apps: []
  };

  fs.mkdirSync(path.dirname(configPath), { recursive: true });
  fs.writeFileSync(configPath, `${JSON.stringify(config, null, 2)}\n`, { mode: 0o600 });

  console.log('');
  console.log('  PC registered successfully.');
  console.log(`  Name:        ${body.agent.name}`);
  console.log(`  Address:     ${formatAddress(body.agent.address)}`);
  console.log(`  Approval:    ${body.agent.requireApproval ? 'person at the PC must approve' : 'auto-approve'}`);
  console.log(`  Config:      ${configPath}`);
  console.log(`  Passwords:   the password you just entered (not stored in the config)`);
  console.log('');
  console.log('  Start the agent with:  npm run agent');
  console.log('');
}

function loadConfig(flags) {
  const configPath = flags.config ? path.resolve(flags.config) : CONFIG_PATH;
  if (!fs.existsSync(configPath)) {
    throw new Error(`Config not found at ${configPath}. Run "npm run agent:register" first.`);
  }
  const config = JSON.parse(fs.readFileSync(configPath, 'utf8'));
  for (const key of ['serverUrl', 'agentId', 'address', 'agentKey']) {
    if (!config[key]) throw new Error(`Config is missing "${key}". Re-register this PC.`);
  }
  config.serverUrl = normalizeServerUrl(config.serverUrl);
  config.capture = {
    maxWidth: clampInt(config.capture && config.capture.maxWidth, 480, 2560, 1280),
    quality: clampInt(config.capture && config.capture.quality, 20, 90, 55),
    fps: clampInt(config.capture && config.capture.fps, 1, 30, 15),
    monitor: clampInt(config.capture && config.capture.monitor, 0, 15, 0)
  };
  config.requireApproval = config.requireApproval !== false;
  config.allowAnyApp = config.allowAnyApp === true && process.platform === 'win32';
  return { config, configPath };
}

function clampInt(value, min, max, fallback) {
  const number = Number(value);
  if (!Number.isFinite(number)) return fallback;
  return Math.min(max, Math.max(min, Math.round(number)));
}

function toWsUrl(serverUrl, pathSuffix) {
  return `${serverUrl.replace(/^http/, 'ws')}${pathSuffix}`;
}

function execFileAsync(file, args, timeout = 15_000) {
  return new Promise((resolve, reject) => {
    execFile(file, args, { windowsHide: true, timeout }, (error, stdout, stderr) => {
      if (error) {
        reject(new Error((stderr || error.message || '').trim() || `${file} failed`));
        return;
      }
      resolve({ stdout, stderr });
    });
  });
}

async function runAgent(flags) {
  const { config, configPath } = loadConfig(flags);
  if (flags['no-approval']) config.requireApproval = false;
  const dryRun = Boolean(flags['dry-run']) || process.env.DRY_RUN === '1' || config.dryRun === true;
  const autoAccept = process.env.AUTO_ACCEPT === '1';

  if (process.platform !== 'win32') {
    throw new Error('The screen capture and input helper currently supports Windows only. The relay server runs anywhere Node.js is available.');
  }

  buildHelper();

  const capture = new CaptureClient(helperPath);
  capture.on('log', (message) => log(message));
  capture.on('exit', (code) => {
    if (code !== 0) error(`[capture] helper stopped unexpectedly (code ${code}).`);
  });

  const input = new InputClient(helperPath, log);

  let displayInfo = null;
  for (let attempt = 1; attempt <= 3; attempt += 1) {
    try {
      capture.start();
      displayInfo = await capture.displays();
      break;
    } catch (err) {
      error(`[capture] Could not start screen capture (attempt ${attempt}/3): ${err.message}`);
      capture.stop();
      await delay(700);
    }
  }
  if (!displayInfo) throw new Error('Screen capture could not start.');

  let displays = displayInfo.displays;
  if (!displays.length) throw new Error('No displays were detected.');
  let selectedMonitor = Math.min(config.capture.monitor, displays.length - 1);
  config.capture.monitor = selectedMonitor;

  const apps = buildAppCatalog(config);
  const appMap = new Map(apps.map((app) => [app.id, app]));
  const publicApps = publicCatalog(apps);

  log(`Displays: ${displays.map((d) => `${d.width}x${d.height}${d.primary ? ' primary' : ''}`).join(', ')}`);
  log(`Apps: ${apps.length} available (${publicApps.length} sent to clients)`);
  log(
    `Address ${formatAddress(config.address)} · server ${config.serverUrl} · approval ${
      config.requireApproval ? 'required' : 'auto'
    }${dryRun ? ' · DRY RUN (input disabled)' : ''}`
  );
  if (autoAccept) log('AUTO_ACCEPT=1: incoming connections will be accepted without a prompt.');

  let ws = null;
  let connected = false;
  let shuttingDown = false;
  let authRejected = false;
  let reconnectDelay = 1000;
  let reconnectTimer = null;
  let activeSession = null;
  let capturing = false;
  let captureTimer = null;
  let pendingApproval = null;
  const stats = { frames: 0, bytes: 0, since: Date.now(), consecutiveErrors: 0 };
  let lastFrameAt = 0;
  let measuredFps = 0;

  function send(payload) {
    if (!ws || ws.readyState !== WebSocket.OPEN) return false;
    try {
      ws.send(JSON.stringify(payload));
      return true;
    } catch {
      return false;
    }
  }

  function notify(level, message) {
    if (!activeSession) {
      log(`[notice] ${message}`);
      return;
    }
    send({ type: 'notice', sessionId: activeSession.id, level, message });
  }

  function releaseAllInputs() {
    try {
      input.releaseAll();
    } catch {
      // ignore
    }
  }

  function beginSession(session) {
    if (activeSession && activeSession.id === session.id && capturing) return;
    activeSession = session;
    log('');
    log('┌────────────────────────────────────────────');
    log(`│ Remote session active: ${session.clientName || 'client'}`);
    log(`│ Session: ${session.id}`);
    log('│ Screen sharing is ON. Press Ctrl+C to stop the agent.');
    log('└────────────────────────────────────────────');
    log('');
    startCapture();
  }

  function endSession(reason) {
    if (!activeSession) return;
    const id = activeSession.id;
    stopCapture();
    releaseAllInputs();
    activeSession = null;
    log(`Session ${id} ended${reason ? `: ${reason}` : ''}.`);
  }

  function startCapture() {
    if (capturing) return;
    capturing = true;
    stats.frames = 0;
    stats.bytes = 0;
    stats.since = Date.now();
    stats.consecutiveErrors = 0;
    log('[capture] screen sharing started');
    scheduleCapture(0);
  }

  function stopCapture() {
    if (!capturing) return;
    capturing = false;
    if (captureTimer) {
      clearTimeout(captureTimer);
      captureTimer = null;
    }
    log('[capture] screen sharing paused');
  }

  function scheduleCapture(delayMs) {
    if (!capturing) return;
    if (captureTimer) clearTimeout(captureTimer);
    captureTimer = setTimeout(captureOnce, Math.max(0, delayMs));
  }

  async function captureOnce() {
    if (!capturing) return;
    if (!ws || ws.readyState !== WebSocket.OPEN) {
      scheduleCapture(500);
      return;
    }

    const startedAt = Date.now();
    try {
      if (!capture.running) capture.start();
      const frame = await capture.capture({
        width: config.capture.maxWidth,
        quality: config.capture.quality,
        monitor: config.capture.monitor
      });
      if (!capturing) return;

      const now = Date.now();
      if (lastFrameAt) {
        const instant = (now - lastFrameAt) / 1000;
        if (instant > 0) measuredFps = Number((1 / instant).toFixed(1));
      }
      lastFrameAt = now;

      const header = { ...frame.header, fps: measuredFps };
      const headerBuffer = Buffer.from(JSON.stringify(header));
      const frameBuffer = Buffer.allocUnsafe(4 + headerBuffer.length + frame.jpeg.length);
      frameBuffer.writeUInt32LE(headerBuffer.length, 0);
      headerBuffer.copy(frameBuffer, 4);
      frame.jpeg.copy(frameBuffer, 4 + headerBuffer.length);

      if (ws.bufferedAmount < 4 * 1024 * 1024 && frameBuffer.length <= 8 * 1024 * 1024) {
        ws.send(frameBuffer, { binary: true });
        stats.frames += 1;
        stats.bytes += frameBuffer.length;
        stats.consecutiveErrors = 0;
      }

      const elapsed = Date.now() - stats.since;
      if (elapsed >= 2000) {
        const fps = Number(((stats.frames * 1000) / elapsed).toFixed(1));
        const kbps = Number(((stats.bytes * 8) / elapsed).toFixed(1));
        send({ type: 'stats', fps, kbps, width: header.w, height: header.h });
        stats.frames = 0;
        stats.bytes = 0;
        stats.since = Date.now();
      }

      const interval = 1000 / config.capture.fps;
      scheduleCapture(Math.max(5, interval - (Date.now() - startedAt)));
    } catch (err) {
      stats.consecutiveErrors += 1;
      if (stats.consecutiveErrors === 1) error(`[capture] ${err.message}`);
      if (stats.consecutiveErrors >= 3) {
        capture.stop();
        stats.consecutiveErrors = 0;
        scheduleCapture(1200);
      } else {
        scheduleCapture(600);
      }
    }
  }

  function displayForInput() {
    return displays[config.capture.monitor] || displays[0];
  }

  function toPixels(x, y) {
    const display = displayForInput();
    const px = Math.min(display.width + display.x - 1, Math.max(display.x, Math.round(display.x + x * display.width)));
    const py = Math.min(display.height + display.y - 1, Math.max(display.y, Math.round(display.y + y * display.height)));
    return { x: px, y: py, display };
  }

  function applyInput(command) {
    if (!activeSession || !command || typeof command.type !== 'string') return;
    if (dryRun) {
      if (command.type !== 'mouse.move') log(`[dry-run] input: ${JSON.stringify(command)}`);
      return;
    }

    try {
      switch (command.type) {
        case 'mouse.move': {
          const p = toPixels(command.x, command.y);
          input.send({ cmd: 'move', x: p.x, y: p.y });
          break;
        }
        case 'mouse.down':
        case 'mouse.up': {
          const p = toPixels(command.x, command.y);
          input.send({ cmd: 'button', x: p.x, y: p.y, button: command.button, down: command.type === 'mouse.down' });
          break;
        }
        case 'mouse.click': {
          const p = toPixels(command.x, command.y);
          input.send({ cmd: 'button', x: p.x, y: p.y, button: command.button, down: true });
          input.send({ cmd: 'button', x: p.x, y: p.y, button: command.button, down: false });
          break;
        }
        case 'mouse.scroll': {
          const p = toPixels(command.x, command.y);
          input.send({
            cmd: 'wheel',
            x: p.x,
            y: p.y,
            delta: command.delta,
            horizontal: command.horizontal === true
          });
          break;
        }
        case 'key.down':
          input.send({ cmd: 'key', vk: command.vk, down: true });
          break;
        case 'key.up':
          input.send({ cmd: 'key', vk: command.vk, down: false });
          break;
        case 'key.press':
          input.send({ cmd: 'press', vk: command.vk });
          break;
        case 'text':
          input.send({ cmd: 'text', text: command.text });
          break;
        case 'hotkey':
          input.send({ cmd: 'hotkey', vks: command.vks });
          break;
        default:
          break;
      }
    } catch (err) {
      error(`[input] ${err.message}`);
    }
  }

  function applyControl(control) {
    if (!control) return;
    if (control.action === 'quality') {
      config.capture.fps = clampInt(control.fps, 1, 30, config.capture.fps);
      config.capture.maxWidth = clampInt(control.width, 480, 2560, config.capture.maxWidth);
      config.capture.quality = clampInt(control.quality, 20, 90, config.capture.quality);
      log(
        `[quality] ${config.capture.maxWidth}px · q${config.capture.quality} · ${config.capture.fps} fps`
      );
      return;
    }
    if (control.action === 'monitor') {
      if (control.index >= 0 && control.index < displays.length) {
        config.capture.monitor = control.index;
        log(`[monitor] switched to display ${control.index + 1} (${displays[control.index].width}x${displays[control.index].height})`);
      } else {
        notify('warn', 'That monitor is not available.');
      }
      return;
    }
    if (control.action === 'release-all') {
      releaseAllInputs();
      log('[input] released all keys and buttons');
    }
  }

  async function applySystem(command) {
    const action = command.action;
    const delaySeconds = clampInt(command.delaySeconds, 0, 300, 30);
    if (dryRun) {
      notify('warn', `Dry run: "${action}" was not executed.`);
      log(`[dry-run] system command: ${action}`);
      return;
    }

    try {
      if (action === 'lock') {
        await execFileAsync('rundll32.exe', ['user32.dll,LockWorkStation']);
        notify('info', 'Workstation locked.');
      } else if (action === 'sleep') {
        await execFileAsync('rundll32.exe', ['powrprof.dll,SetSuspendState', '0,1,0']);
        notify('info', 'PC is going to sleep.');
      } else if (action === 'shutdown') {
        await execFileAsync('shutdown.exe', ['/s', '/t', String(delaySeconds), '/c', 'DeskLink remote shutdown']);
        notify('warn', `Shutting down in ${delaySeconds} seconds. Use cancel shutdown to abort.`);
      } else if (action === 'restart') {
        await execFileAsync('shutdown.exe', ['/r', '/t', String(delaySeconds), '/c', 'DeskLink remote restart']);
        notify('warn', `Restarting in ${delaySeconds} seconds. Use cancel shutdown to abort.`);
      } else if (action === 'logoff') {
        await execFileAsync('shutdown.exe', ['/l']);
        notify('warn', 'Signing out.');
      } else if (action === 'cancel-shutdown') {
        await execFileAsync('shutdown.exe', ['/a']);
        notify('info', 'Pending shutdown or restart cancelled.');
      } else {
        notify('error', `Unknown system action: ${action}`);
      }
      log(`[system] ${action} (delay ${delaySeconds}s)`);
    } catch (err) {
      notify('error', `System command failed: ${err.message}`);
      error(`[system] ${action} failed: ${err.message}`);
    }
  }

  function launchApp(command) {
    let app = null;
    if (command.appId) {
      app = appMap.get(command.appId) || null;
    } else if (command.path && config.allowAnyApp) {
      const target = String(command.path);
      const extension = path.extname(target).toLowerCase();
      if ((extension === '.exe' || extension === '.lnk') && fs.existsSync(target)) {
        app = {
          id: null,
          name: path.basename(target),
          path: target,
          args: [],
          type: extension === '.lnk' ? 'lnk' : 'exe'
        };
      }
    }

    if (!app) {
      notify('error', 'That app is not available. Add it to the agent app list first.');
      return;
    }
    if (dryRun) {
      notify('warn', `Dry run: would open ${app.name}.`);
      log(`[dry-run] launch ${app.name}`);
      return;
    }

    let target = app.path;
    let args = Array.isArray(app.args) ? app.args.slice() : [];
    if (app.type === 'lnk' || target.toLowerCase().endsWith('.lnk')) {
      args = [app.path];
      target = 'explorer.exe';
    }

    try {
      const child = spawn(target, args, {
        detached: true,
        stdio: 'ignore',
        windowsHide: false
      });
      child.on('error', (err) => {
        notify('error', `Could not open ${app.name}: ${err.message}`);
        error(`[launch] ${app.name}: ${err.message}`);
      });
      child.unref();
      notify('info', `Opening ${app.name} on the PC.`);
      log(`[launch] ${app.name} (${app.path})`);
    } catch (err) {
      notify('error', `Could not open ${app.name}: ${err.message}`);
    }
  }

  function cancelApprovalPrompt(reason) {
    if (!pendingApproval) return;
    const prompt = pendingApproval;
    pendingApproval = null;
    prompt.finish(false, reason || 'cancelled');
  }

  function handleSessionRequest(request) {
    const session = request.session;
    if (!session || !session.id) return;
    log('');
    log(`Incoming connection request from "${session.clientName || 'unknown'}" (${session.ip || 'unknown IP'})`);

    if (!config.requireApproval || autoAccept) {
      send({ type: 'session-decision', sessionId: session.id, accept: true, reason: 'agent auto-approved' });
      log('Auto-approved by agent configuration.');
      return;
    }

    if (!process.stdin.isTTY) {
      log('No interactive terminal is attached, so the request will be denied.');
      log('For unattended access, register or run the agent with --no-approval.');
      send({
        type: 'session-decision',
        sessionId: session.id,
        accept: false,
        reason: 'no interactive approval prompt available'
      });
      return;
    }

    process.stdout.write('\u0007');
    const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
    let finished = false;
    const timeout = setTimeout(() => finish(false, 'no response from the PC'), 50_000);

    function finish(accept, reason) {
      if (finished) return;
      finished = true;
      clearTimeout(timeout);
      pendingApproval = null;
      try {
        rl.close();
      } catch {
        // ignore
      }
      send({
        type: 'session-decision',
        sessionId: session.id,
        accept,
        reason
      });
      log(accept ? 'Connection approved.' : `Connection denied: ${reason}`);
    }

    pendingApproval = { sessionId: session.id, finish };
    rl.question('Allow this connection? [y/N] ', (answer) => {
      const yes = /^y(es)?$/i.test(String(answer).trim());
      finish(yes, yes ? 'approved at the PC' : 'denied at the PC');
    });
    rl.on('SIGINT', () => {
      finish(false, 'agent shutting down');
      shutdown('SIGINT');
    });
  }

  function handleMessage(raw) {
    if (typeof raw !== 'string' && !Buffer.isBuffer(raw)) return;
    let message;
    try {
      message = JSON.parse(raw.toString());
    } catch {
      return;
    }

    switch (message.type) {
      case 'auth.ok':
        connected = true;
        reconnectDelay = 1000;
        log(`Connected to server. Agent status: ${message.agent ? message.agent.name : config.agentId}`);
        break;
      case 'session-request':
        handleSessionRequest(message);
        break;
      case 'session-state':
        if (message.status === 'active' && message.session) {
          beginSession(message.session);
        } else if (message.status === 'ended') {
          endSession(message.session && message.session.reason);
        } else if (message.status === 'denied') {
          cancelApprovalPrompt('session denied');
        }
        break;
      case 'session-cancelled':
        cancelApprovalPrompt(message.reason || 'cancelled by server');
        break;
      case 'input':
        applyInput(message.input);
        break;
      case 'control':
        applyControl(message.control);
        break;
      case 'system':
        applySystem(message);
        break;
      case 'launch':
        launchApp(message);
        break;
      case 'client-connected':
        if (activeSession) startCapture();
        break;
      case 'client-disconnected':
        stopCapture();
        releaseAllInputs();
        log('[session] client paused; waiting for it to reconnect.');
        break;
      case 'error':
        error(`[server] ${message.message || 'unknown error'}`);
        break;
      case 'pong':
        break;
      default:
        break;
    }
  }

  function connect() {
    if (shuttingDown || authRejected) return;
    const url = toWsUrl(config.serverUrl, '/ws/agent');
    log(`[ws] connecting to ${url}`);
    let socket;
    try {
      socket = new WebSocket(url, { handshakeTimeout: 15_000 });
    } catch (err) {
      error(`[ws] ${err.message}`);
      scheduleReconnect();
      return;
    }
    ws = socket;

    socket.on('open', () => {
      send({
        type: 'auth',
        agentKey: config.agentKey,
        protocol: 1,
        version: VERSION,
        hostname: os.hostname(),
        requireApproval: config.requireApproval,
        allowAnyApp: config.allowAnyApp,
        apps: publicApps,
        displays
      });
    });

    socket.on('message', (data, isBinary) => {
      if (isBinary) return;
      handleMessage(data);
    });

    socket.on('error', (err) => {
      if (!connected) log(`[ws] ${err.message}`);
    });

    socket.on('close', (code, reasonBuffer) => {
      const reason = reasonBuffer ? reasonBuffer.toString() : '';
      const wasConnected = connected;
      connected = false;
      ws = null;
      endSession('connection to server closed');
      cancelApprovalPrompt('connection closed');

      if (shuttingDown) return;
      if (code === 4004) {
        authRejected = true;
        error(`[ws] The server rejected this agent key. Re-register the PC or fix agent/config.json. ${reason}`.trim());
        process.exitCode = 1;
        return;
      }
      if (code === 4000) {
        authRejected = true;
        error(`[ws] Another agent instance connected with the same key. This one will stop. ${reason}`.trim());
        process.exitCode = 1;
        return;
      }
      log(`[ws] disconnected${wasConnected ? '' : ' (never connected)'}${reason ? `: ${reason}` : ''}`);
      scheduleReconnect();
    });
  }

  function scheduleReconnect() {
    if (shuttingDown || authRejected || reconnectTimer) return;
    const wait = reconnectDelay;
    reconnectDelay = Math.min(30_000, reconnectDelay * 2);
    log(`[ws] retrying in ${Math.round(wait / 1000)}s`);
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null;
      connect();
    }, wait);
  }

  function shutdown(signal) {
    if (shuttingDown) return;
    shuttingDown = true;
    log(`\n[agent] ${signal} received, closing...`);
    if (pendingApproval) pendingApproval.finish(false, 'agent shutting down');
    stopCapture();
    releaseAllInputs();
    if (ws) {
      try {
        ws.close(1000, 'Agent shutting down');
      } catch {
        // ignore
      }
    }
    setTimeout(() => {
      input.stop();
      capture.stop();
      process.exit(0);
    }, 500).unref();
  }

  process.on('SIGINT', () => shutdown('SIGINT'));
  process.on('SIGTERM', () => shutdown('SIGTERM'));
  process.on('uncaughtException', (err) => {
    error('[agent] uncaught exception:', err);
  });
  process.on('unhandledRejection', (err) => {
    error('[agent] unhandled rejection:', err);
  });

  log(`Agent config: ${configPath}`);
  connect();
}

async function main() {
  let flags;
  try {
    flags = parseArgs(process.argv.slice(2));
  } catch (err) {
    error(err.message);
    printHelp();
    process.exit(2);
  }

  if (flags.help) {
    printHelp();
    return;
  }

  if (flags._[0] === 'register') {
    try {
      await register(flags);
    } catch (err) {
      error(`[register] ${err.message}`);
      process.exit(1);
    }
    return;
  }

  if (flags._[0] && flags._[0] !== 'run') {
    error(`Unknown command: ${flags._[0]}`);
    printHelp();
    process.exit(2);
  }

  try {
    await runAgent(flags);
  } catch (err) {
    error(`[agent] ${err.message}`);
    process.exit(1);
  }
}

main();
