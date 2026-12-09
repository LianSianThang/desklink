'use strict';

const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');

const BIN_DIR = path.join(__dirname, '..', 'bin');
const SOURCE = path.join(__dirname, 'RemoteHelper.cs');
const OUTPUT = path.join(BIN_DIR, 'RemoteHelper.exe');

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

function buildHelper({ force = false } = {}) {
  if (process.platform !== 'win32') {
    throw new Error('The DeskLink PC agent helper only builds on Windows.');
  }

  const frameworkDir = findFrameworkDir();
  if (!frameworkDir) {
    throw new Error(
      'Could not find the .NET Framework compiler (csc.exe). Windows 10/11 normally includes it. ' +
        'Install .NET Framework 4.8 or run the agent on a Windows PC with the framework installed.'
    );
  }

  if (!force && fs.existsSync(OUTPUT) && fs.statSync(OUTPUT).mtimeMs >= fs.statSync(SOURCE).mtimeMs) {
    return OUTPUT;
  }

  fs.mkdirSync(BIN_DIR, { recursive: true });
  const csc = path.join(frameworkDir, 'csc.exe');
  const refs = ['System.dll', 'System.Core.dll', 'System.Windows.Forms.dll', 'System.Drawing.dll', 'System.Web.Extensions.dll']
    .map((name) => path.join(frameworkDir, name))
    .filter((ref) => fs.existsSync(ref));

  const args = [
    '/nologo',
    '/optimize+',
    '/target:exe',
    '/platform:anycpu',
    `/out:${OUTPUT}`,
    ...refs.map((ref) => `/r:${ref}`),
    SOURCE
  ];

  const result = spawnSync(csc, args, { encoding: 'utf8', windowsHide: true });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    const output = `${result.stdout || ''}\n${result.stderr || ''}`.trim();
    throw new Error(`Building RemoteHelper.exe failed:\n${output}`);
  }
  if (!fs.existsSync(OUTPUT)) {
    throw new Error('The compiler finished but RemoteHelper.exe was not created.');
  }
  console.log(`[helper] built ${OUTPUT}`);
  return OUTPUT;
}

if (require.main === module) {
  try {
    buildHelper({ force: process.argv.includes('--force') });
    console.log('[helper] ready');
  } catch (error) {
    console.error(`[helper] ${error.message}`);
    process.exit(1);
  }
}

module.exports = { buildHelper, helperPath: OUTPUT, sourcePath: SOURCE };
