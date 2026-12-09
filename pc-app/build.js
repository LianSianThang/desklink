'use strict';

/**
 * Builds the native DeskLink PC app with the C# 5 compiler that ships with the
 * .NET Framework. No Visual Studio or NuGet is needed on the target PC.
 */

const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');
const { buildHelper } = require('../agent/windows/build');

const ROOT = path.join(__dirname, '..');
const SRC_DIR = path.join(__dirname, 'src');
const BIN_DIR = path.join(__dirname, 'bin');
const OUTPUT = path.join(BIN_DIR, 'DeskLinkPc.exe');

function findFrameworkDir() {
  const candidates = [
    'C:\\Windows\\Microsoft.NET\\Framework64\\v4.0.30319',
    'C:\\Windows\\Microsoft.NET\\Framework\\v4.0.30319'
  ];
  for (const dir of candidates) {
    if (fs.existsSync(path.join(dir, 'csc.exe'))) return dir;
  }
  return null;
}

function listSources(dir) {
  const files = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) files.push(...listSources(full));
    else if (entry.name.endsWith('.cs')) files.push(full);
  }
  return files;
}

function buildPcApp({ force = false } = {}) {
  if (process.platform !== 'win32') {
    throw new Error('The DeskLink PC app only builds on Windows.');
  }

  const frameworkDir = findFrameworkDir();
  if (!frameworkDir) {
    throw new Error(
      'Could not find the .NET Framework compiler (csc.exe). Install .NET Framework 4.8 and try again.'
    );
  }

  // Build the helper first: it is compiled into DeskLinkPc.exe as a resource,
  // so the release app is a single executable with no side-car files.
  const helper = buildHelper({ force });
  const helperTarget = path.join(BIN_DIR, 'RemoteHelper.exe');

  const sources = listSources(SRC_DIR);
  const newest = Math.max(
    fs.statSync(helper).mtimeMs,
    sources.reduce(
      (latest, file) => Math.max(latest, fs.statSync(file).mtimeMs),
      0
    )
  );

  if (
    !force &&
    fs.existsSync(OUTPUT) &&
    fs.statSync(OUTPUT).mtimeMs >= newest
  ) {
    console.log('[pc-app] up to date');
  } else {
    fs.mkdirSync(BIN_DIR, { recursive: true });
    const csc = path.join(frameworkDir, 'csc.exe');
    const refs = [
      'System.dll',
      'System.Core.dll',
      'System.Windows.Forms.dll',
      'System.Drawing.dll',
      'System.Web.Extensions.dll',
      'System.Security.dll'
    ]
      .map((name) => path.join(frameworkDir, name))
      .filter((ref) => fs.existsSync(ref));

    const args = [
      '/nologo',
      '/optimize+',
      '/target:winexe',
      '/platform:anycpu',
      '/langversion:5',
      '/codepage:65001',
      '/utf8output',
      `/out:${OUTPUT}`,
      `/resource:${helper},DeskLink.RemoteHelper.exe`,
      ...refs.map((ref) => `/r:${ref}`),
      ...sources
    ];

    const result = spawnSync(csc, args, {
      encoding: 'utf8',
      windowsHide: true,
      cwd: ROOT
    });
    if (result.error) throw result.error;
    if (result.status !== 0) {
      const output = `${result.stdout || ''}\n${result.stderr || ''}`.trim();
      throw new Error(`Building DeskLinkPc.exe failed:\n${output}`);
    }
    if (!fs.existsSync(OUTPUT)) {
      throw new Error('The compiler finished but DeskLinkPc.exe was not created.');
    }
    console.log(`[pc-app] built ${OUTPUT}`);
  }

  if (
    !fs.existsSync(helperTarget) ||
    fs.statSync(helper).mtimeMs > fs.statSync(helperTarget).mtimeMs
  ) {
    fs.copyFileSync(helper, helperTarget);
    console.log(`[pc-app] helper copied from ${path.relative(ROOT, helper)}`);
  }

  console.log('[pc-app] ready:', path.relative(ROOT, OUTPUT));
  return OUTPUT;
}

if (require.main === module) {
  try {
    buildPcApp({ force: process.argv.includes('--force') });
  } catch (error) {
    console.error(`[pc-app] ${error.message}`);
    process.exit(1);
  }
}

module.exports = { buildPcApp, outputPath: OUTPUT };
