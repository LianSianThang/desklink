'use strict';

const BUTTONS = new Set(['left', 'right', 'middle']);
const INPUT_TYPES = new Set([
  'mouse.move',
  'mouse.down',
  'mouse.up',
  'mouse.click',
  'mouse.scroll',
  'key.down',
  'key.up',
  'key.press',
  'text',
  'hotkey'
]);

const SYSTEM_ACTIONS = new Set([
  'lock',
  'sleep',
  'shutdown',
  'restart',
  'logoff',
  'cancel-shutdown'
]);

function isUnit(value) {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0 && value <= 1;
}

function isVk(value) {
  return Number.isInteger(value) && value >= 1 && value <= 255;
}

function validInput(input) {
  if (!input || typeof input !== 'object' || Array.isArray(input)) {
    return 'Input must be an object.';
  }
  if (!INPUT_TYPES.has(input.type)) {
    return `Unknown input type. Expected one of: ${[...INPUT_TYPES].join(', ')}.`;
  }

  if (input.type.startsWith('mouse.') && input.type !== 'mouse.scroll') {
    if (!isUnit(input.x) || !isUnit(input.y)) return 'x and y must be normalized numbers between 0 and 1.';
  }
  if (input.type === 'mouse.scroll') {
    if (!isUnit(input.x) || !isUnit(input.y)) return 'x and y must be normalized numbers between 0 and 1.';
    if (!Number.isInteger(input.delta) || Math.abs(input.delta) > 50) {
      return 'delta must be an integer between -50 and 50 wheel clicks.';
    }
    if (input.horizontal !== undefined && typeof input.horizontal !== 'boolean') {
      return 'horizontal must be a boolean.';
    }
  }
  if (input.type === 'mouse.down' || input.type === 'mouse.up' || input.type === 'mouse.click') {
    if (!BUTTONS.has(input.button)) return 'button must be left, right or middle.';
  }
  if (input.type === 'key.down' || input.type === 'key.up' || input.type === 'key.press') {
    if (!isVk(input.vk)) return 'vk must be an integer between 1 and 255.';
  }
  if (input.type === 'text') {
    if (typeof input.text !== 'string' || input.text.length < 1) return 'text must be a non-empty string.';
    if (input.text.length > 4096) return 'text must be at most 4096 characters.';
  }
  if (input.type === 'hotkey') {
    if (!Array.isArray(input.vks) || input.vks.length < 1 || input.vks.length > 6) {
      return 'vks must be an array of 1 to 6 virtual-key codes.';
    }
    if (!input.vks.every(isVk)) return 'Every vk must be an integer between 1 and 255.';
  }
  return null;
}

function validControl(control) {
  if (!control || typeof control !== 'object' || Array.isArray(control)) return 'Control must be an object.';
  switch (control.action) {
    case 'quality': {
      if (!Number.isInteger(control.fps) || control.fps < 1 || control.fps > 30) return 'fps must be 1-30.';
      if (!Number.isInteger(control.width) || control.width < 480 || control.width > 2560) {
        return 'width must be 480-2560.';
      }
      if (!Number.isInteger(control.quality) || control.quality < 20 || control.quality > 90) {
        return 'quality must be 20-90.';
      }
      return null;
    }
    case 'monitor': {
      if (!Number.isInteger(control.index) || control.index < 0 || control.index > 15) {
        return 'index must be a monitor index (0-15).';
      }
      return null;
    }
    case 'release-all':
      return null;
    case 'disconnect':
      return null;
    default:
      return 'Unknown control action. Expected quality, monitor, release-all or disconnect.';
  }
}

function validateSystem(body) {
  if (!body || typeof body !== 'object') return 'Body must be an object.';
  if (!SYSTEM_ACTIONS.has(body.action)) {
    return `action must be one of: ${[...SYSTEM_ACTIONS].join(', ')}.`;
  }
  if (body.confirm !== true) return 'confirm must be true. This is a destructive system command.';
  if (body.delaySeconds !== undefined) {
    if (!Number.isInteger(body.delaySeconds) || body.delaySeconds < 0 || body.delaySeconds > 300) {
      return 'delaySeconds must be an integer between 0 and 300.';
    }
  }
  return null;
}

module.exports = { validInput, validControl, validateSystem, INPUT_TYPES, SYSTEM_ACTIONS };
