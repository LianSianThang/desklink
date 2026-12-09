'use strict';

const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');

const DEFAULT_APPS = [
  { id: 'notepad', name: 'Notepad', path: 'notepad.exe', category: 'Utilities' },
  { id: 'calculator', name: 'Calculator', path: 'calc.exe', category: 'Utilities' },
  { id: 'paint', name: 'Paint', path: 'mspaint.exe', category: 'Utilities' },
  { id: 'explorer', name: 'File Explorer', path: 'explorer.exe', category: 'Windows' },
  { id: 'taskmgr', name: 'Task Manager', path: 'taskmgr.exe', category: 'Windows' },
  { id: 'cmd', name: 'Command Prompt', path: 'cmd.exe', category: 'Windows' },
  { id: 'powershell', name: 'PowerShell', path: 'powershell.exe', category: 'Windows' },
  { id: 'settings', name: 'Settings', path: 'explorer.exe', args: ['ms-settings:'], category: 'Windows' },
  { id: 'control', name: 'Control Panel', path: 'control.exe', category: 'Windows' }
];

const SKIP_WORDS = [
  'uninstall',
  'remove ',
  'readme',
  'read me',
  'documentation',
  'release notes',
  'website',
  'help',
  'changelog',
  'license'
];

function slug(value) {
  return String(value)
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 40);
}

function titleFromFile(file) {
  return path
    .basename(file, path.extname(file))
    .replace(/[_-]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function scanStartMenu() {
  const roots = [];
  if (process.env.ProgramData) {
    roots.push({ dir: path.join(process.env.ProgramData, 'Microsoft', 'Windows', 'Start Menu', 'Programs'), scope: 'All users' });
  }
  if (process.env.APPDATA) {
    roots.push({ dir: path.join(process.env.APPDATA, 'Microsoft', 'Windows', 'Start Menu', 'Programs'), scope: 'User' });
  }

  const found = [];
  const seenNames = new Set();
  const maxApps = 240;

  function walk(dir, root, depth) {
    if (found.length >= maxApps || depth > 5) return;
    let entries;
    try {
      entries = fs.readdirSync(dir, { withFileTypes: true });
    } catch {
      return;
    }
    for (const entry of entries) {
      if (found.length >= maxApps) return;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) {
        walk(full, root, depth + 1);
        continue;
      }
      if (!entry.isFile() || path.extname(entry.name).toLowerCase() !== '.lnk') continue;

      const name = titleFromFile(entry.name);
      if (!name || name.length > 70) continue;
      const lower = name.toLowerCase();
      if (seenNames.has(lower)) continue;
      if (SKIP_WORDS.some((word) => lower.includes(word))) continue;

      const relative = path.relative(root.dir, dir);
      const category = relative && relative !== '.' ? relative.split(path.sep)[0] : root.scope;
      const id = `sm_${crypto.createHash('sha1').update(full).digest('hex').slice(0, 12)}`;
      seenNames.add(lower);
      found.push({
        id,
        name,
        path: full,
        type: 'lnk',
        category: category.slice(0, 40)
      });
    }
  }

  for (const root of roots) walk(root.dir, root, 0);
  return found;
}

function customApps(list) {
  if (!Array.isArray(list)) return [];
  const result = [];
  for (const item of list.slice(0, 100)) {
    if (!item || typeof item.path !== 'string' || !item.path.trim()) continue;
    const name = String(item.name || path.basename(item.path)).slice(0, 64);
    const id = String(item.id || `custom_${slug(name)}`).slice(0, 64);
    const type = item.type === 'lnk' || item.path.toLowerCase().endsWith('.lnk') ? 'lnk' : 'exe';
    result.push({
      id,
      name,
      path: item.path,
      args: Array.isArray(item.args) ? item.args.map(String).slice(0, 8) : [],
      type,
      category: String(item.category || 'Custom').slice(0, 40)
    });
  }
  return result;
}

function buildAppCatalog(config) {
  const apps = [];
  const seenIds = new Set();
  const seenNames = new Set();

  function add(app) {
    if (!app || seenIds.has(app.id) || seenNames.has(app.name.toLowerCase())) return;
    seenIds.add(app.id);
    seenNames.add(app.name.toLowerCase());
    apps.push(app);
  }

  for (const app of DEFAULT_APPS) add({ ...app });
  for (const app of customApps(config.apps)) add(app);

  if (process.platform === 'win32') {
    for (const app of scanStartMenu()) add(app);
  }

  apps.sort((a, b) => {
    if (a.category !== b.category) return a.category.localeCompare(b.category);
    return a.name.localeCompare(b.name);
  });

  return apps.slice(0, 300);
}

function publicCatalog(apps) {
  return apps.map((app) => ({ id: app.id, name: app.name, category: app.category }));
}

module.exports = {
  DEFAULT_APPS,
  buildAppCatalog,
  publicCatalog,
  scanStartMenu
};
