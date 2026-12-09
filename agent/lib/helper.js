'use strict';

const { spawn } = require('child_process');
const { EventEmitter } = require('events');
const fs = require('fs');

const MAX_FRAME_PAYLOAD = 12 * 1024 * 1024;

class CaptureClient extends EventEmitter {
  constructor(exePath) {
    super();
    this.exePath = exePath;
    this.child = null;
    this.buffer = Buffer.alloc(0);
    this.pending = [];
    this.stopping = false;
  }

  get running() {
    return Boolean(this.child);
  }

  start() {
    if (this.child) return;
    if (!fs.existsSync(this.exePath)) {
      throw new Error(`Capture helper not found at ${this.exePath}. Run: npm run build:helper`);
    }

    this.stopping = false;
    this.child = spawn(this.exePath, ['capture'], {
      stdio: ['pipe', 'pipe', 'pipe'],
      windowsHide: true
    });

    this.child.stdout.on('data', (chunk) => this.onData(chunk));
    this.child.stderr.on('data', (chunk) => {
      const text = chunk.toString().trim();
      if (text) this.emit('log', `capture helper: ${text}`);
    });
    this.child.on('error', (error) => {
      this.emit('log', `capture helper process error: ${error.message}`);
      this.failPending(new Error(`Capture helper failed: ${error.message}`));
    });
    this.child.on('exit', (code) => {
      this.child = null;
      this.emit('log', `capture helper exited (code ${code})`);
      this.failPending(new Error('Capture helper exited.'));
      this.emit('exit', code);
    });
  }

  request(command, expect, timeoutMs) {
    this.start();
    return new Promise((resolve, reject) => {
      const entry = {
        expect,
        resolve,
        reject,
        timer: setTimeout(() => {
          const index = this.pending.indexOf(entry);
          if (index !== -1) this.pending.splice(index, 1);
          reject(new Error(`Capture helper timed out after ${timeoutMs}ms.`));
        }, timeoutMs)
      };
      this.pending.push(entry);
      try {
        this.child.stdin.write(`${JSON.stringify(command)}\n`);
      } catch (error) {
        clearTimeout(entry.timer);
        const index = this.pending.indexOf(entry);
        if (index !== -1) this.pending.splice(index, 1);
        reject(error);
      }
    });
  }

  async displays() {
    const result = await this.request({ cmd: 'displays' }, 'json', 8000);
    if (!result || !Array.isArray(result.displays)) throw new Error('Capture helper did not return displays.');
    return result;
  }

  async capture({ width, quality, monitor }) {
    return this.request({ cmd: 'capture', width, quality, monitor }, 'frame', 20_000);
  }

  releasePendingError(message) {
    this.failPending(new Error(message));
  }

  failPending(error) {
    while (this.pending.length) {
      const entry = this.pending.shift();
      clearTimeout(entry.timer);
      entry.reject(error);
    }
  }

  onData(chunk) {
    this.buffer = Buffer.concat([this.buffer, chunk]);
    while (this.buffer.length >= 4) {
      const payloadLength = this.buffer.readUInt32LE(0);
      if (payloadLength < 1 || payloadLength > MAX_FRAME_PAYLOAD) {
        this.emit('log', `capture protocol error: bad payload length ${payloadLength}`);
        this.buffer = Buffer.alloc(0);
        this.failPending(new Error('Capture protocol error.'));
        this.restart();
        return;
      }
      if (this.buffer.length < 4 + payloadLength) break;
      const payload = this.buffer.subarray(4, 4 + payloadLength);
      this.buffer = this.buffer.subarray(4 + payloadLength);
      this.handlePayload(payload);
    }
  }

  handlePayload(payload) {
    const type = payload[0];
    if (type === 1) {
      let message;
      try {
        message = JSON.parse(payload.subarray(1).toString('utf8'));
      } catch {
        return;
      }
      const head = this.pending[0];
      if (!head) return;
      if (message.ok === false) {
        this.pending.shift();
        clearTimeout(head.timer);
        head.reject(new Error(message.error || 'Capture helper returned an error.'));
      } else if (head.expect === 'json') {
        this.pending.shift();
        clearTimeout(head.timer);
        head.resolve(message);
      }
      return;
    }

    if (type === 2) {
      if (payload.length < 4) return;
      const headerLength = payload.readUInt16LE(1);
      if (headerLength < 2 || headerLength > 8192 || payload.length < 3 + headerLength + 2) return;
      let header;
      try {
        header = JSON.parse(payload.subarray(3, 3 + headerLength).toString('utf8'));
      } catch {
        return;
      }
      const jpeg = payload.subarray(3 + headerLength);
      if (jpeg[0] !== 0xff || jpeg[1] !== 0xd8) return;
      const head = this.pending[0];
      if (!head || head.expect !== 'frame') return;
      this.pending.shift();
      clearTimeout(head.timer);
      head.resolve({ header, jpeg });
    }
  }

  restart() {
    this.stop();
    setTimeout(() => {
      if (!this.stopping) {
        try {
          this.start();
          this.emit('restarted');
        } catch (error) {
          this.emit('log', error.message);
        }
      }
    }, 500).unref();
  }

  stop() {
    if (!this.child) return;
    this.stopping = true;
    const child = this.child;
    this.child = null;
    try {
      child.stdin.write('{"cmd":"quit"}\n');
    } catch {
      // ignore
    }
    setTimeout(() => {
      if (!child.killed) child.kill();
    }, 500).unref();
    this.failPending(new Error('Capture helper stopped.'));
  }
}

class InputClient {
  constructor(exePath, log) {
    this.exePath = exePath;
    this.log = log || (() => {});
    this.child = null;
    this.buffer = '';
  }

  start() {
    if (this.child) return;
    if (!fs.existsSync(this.exePath)) {
      throw new Error(`Input helper not found at ${this.exePath}. Run: npm run build:helper`);
    }
    this.child = spawn(this.exePath, ['input'], {
      stdio: ['pipe', 'pipe', 'pipe'],
      windowsHide: true
    });
    this.child.stdout.setEncoding('utf8');
    this.child.stdout.on('data', (chunk) => this.onData(chunk));
    this.child.stderr.on('data', (chunk) => {
      const text = chunk.toString().trim();
      if (text) this.log(`input helper: ${text}`);
    });
    this.child.on('error', (error) => {
      this.log(`input helper process error: ${error.message}`);
      this.child = null;
    });
    this.child.on('exit', (code) => {
      this.log(`input helper exited (code ${code})`);
      this.child = null;
    });
  }

  onData(chunk) {
    this.buffer += chunk;
    const lines = this.buffer.split(/\r?\n/);
    this.buffer = lines.pop() || '';
    for (const line of lines) {
      if (!line.trim()) continue;
      try {
        const message = JSON.parse(line);
        if (message.ok === false) this.log(`input helper error: ${message.error}`);
      } catch {
        // ignore non-JSON diagnostics
      }
    }
  }

  send(command) {
    try {
      this.start();
      this.child.stdin.write(`${JSON.stringify(command)}\n`);
      return true;
    } catch (error) {
      this.log(`could not send input: ${error.message}`);
      return false;
    }
  }

  releaseAll() {
    if (!this.child) return;
    this.send({ cmd: 'releaseall' });
  }

  stop() {
    if (!this.child) return;
    const child = this.child;
    this.child = null;
    try {
      child.stdin.write('{"cmd":"quit"}\n');
    } catch {
      // ignore
    }
    setTimeout(() => {
      if (!child.killed) child.kill();
    }, 500).unref();
  }
}

function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

module.exports = { CaptureClient, InputClient, delay };
