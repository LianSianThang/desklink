'use strict';

const errorResponse = (description) => ({
  description,
  content: {
    'application/json': {
      schema: { $ref: '#/components/schemas/Error' }
    }
  }
});

const problemResponses = {
  400: errorResponse('Validation failed.'),
  401: errorResponse('Missing or invalid bearer token.'),
  403: errorResponse('The token does not have permission for this action.'),
  404: errorResponse('The agent or session was not found.'),
  409: errorResponse('The session is not in a state that allows this action.'),
  429: errorResponse('Too many authentication attempts. Try again later.'),
  500: errorResponse('Unexpected server error.')
};

const security = (...schemes) => schemes.map((scheme) => ({ [scheme]: [] }));

module.exports = {
  openapi: '3.0.3',
  info: {
    title: 'DeskLink Remote Desktop API',
    version: '1.0.0',
    description: `DeskLink is an AnyDesk-style remote desktop backend. A native **Windows PC app** connects outbound to this server, and your **Android phone or tablet** connects to the same server. The server relays screen frames and input, so no router port-forwarding is required.

## Native client flow

1. \`POST /api/auth/register\` (or \`/api/auth/login\`) — create an account and copy the account token.
2. On the PC app, sign in and \`POST /api/devices\` — the PC is now owned by that account.
3. On the Android app, sign in with the same account and \`GET /api/devices\`.
4. \`POST /api/sessions\` with \`{"deviceId":"..."}\` — approval is requested on the PC app.
5. Open \`/ws/client\`, authenticate with the session token, and receive frames. Send input over the same socket.

## Roles and tokens

| Role | Token | Where to get it |
| --- | --- | --- |
| **Admin** | admin key | \`data/server.json\` (printed on first server start) |
| **PC agent** | agent key | returned once by \`POST /api/agents\`; also saved in \`agent/config.json\` |
| **Account** | account token | \`POST /api/auth/register\` or \`/api/auth/login\`; sees only its own devices |
| **Phone / viewer** | session token | returned by \`POST /api/sessions\` |

Use the **Authorize** button to store each token. Endpoints use the right scheme automatically.

## Try the complete flow in Swagger UI

1. **Authorize → AdminKey**: paste the admin key from \`data/server.json\`.
2. \`POST /api/agents\` — register a PC and choose its control password. Copy the returned \`agentKey\` and \`address\`.
3. Save the agent key into \`agent/config.json\` (or run \`npm run agent:register\`), then start \`npm run agent\` on the PC.
4. **Authorize → AgentKey**: paste the agent key.
5. \`POST /api/sessions\` — request a session with the address and password. Copy the session \`token\`.
6. **Authorize → SessionToken**: paste the session token.
7. \`POST /api/sessions/{id}/decision\` with the **AgentKey** authorized (approve or deny the pending request). If approval is enabled, this is what the PC app or agent console would click.
8. \`GET /api/sessions/{id}/snapshot\` — see the latest PC screen as a JPEG.
9. \`POST /api/sessions/{id}/input\` — move the mouse, click, type, or send shortcuts.
10. \`POST /api/sessions/{id}/system\` — lock, sleep, restart or shut down the PC (\`confirm: true\` required).
11. \`GET /api/sessions/{id}/apps\` then \`POST /api/sessions/{id}/apps/launch\` — open an installed app.
12. \`DELETE /api/sessions/{id}\` — end the session.

> Realtime screen sharing is **WebSocket**, not REST. REST is used here for auth, session control, snapshots and the API lessons. Open \`/api/info\` to inspect the realtime endpoints and message protocol.

## WebSocket protocol (for the mobile client)

- **Agent:** connect to \`/ws/agent\`, send \`{"type":"auth","agentKey":"ag_..."}\`.
- **Viewer:** connect to \`/ws/client\`, send \`{"type":"auth","sessionId":"...","token":"st_..."}\`.
- **Frames (server → viewer):** one binary message: \`uint32 LE headerLength\`, UTF-8 JSON header \`{seq,w,h,ts,fps,cursor:{x,y}}\`, then JPEG bytes. Coordinates are normalized 0–1.
- **Input (viewer → server → agent):** \`{"type":"input","input":{...}}\` using the same command objects as \`POST /api/sessions/{id}/input\`.
- **Control:** \`{"type":"control","control":{"action":"quality","fps":15,"width":1280,"quality":55}}\`, \`{"action":"monitor","index":1}\`, \`{"action":"release-all"}\`, or \`{"action":"disconnect"}\`.
- **Session state (server → both):** \`{"type":"session-state","status":"active|ended|denied","session":{...}}\`.

## Safety

This is a real remote-control backend. Use it only on computers you own or administer. The PC app (or the console agent) asks the person at the PC to approve each connection by default and writes an audit log to \`data/audit.jsonl\`. Put the server behind HTTPS (Caddy, Tailscale, Cloudflare Tunnel) before using it over the internet.`
  },
  servers: [{ url: '/', description: 'This DeskLink server' }],
  tags: [
    { name: 'Meta', description: 'Health, version and protocol discovery.' },
    { name: 'Accounts', description: 'Create an account and manage the token used by the PC and Android apps.' },
    { name: 'Devices', description: 'Register PCs under an account and manage the devices it owns.' },
    { name: 'Agents', description: 'Legacy admin-managed PCs that use an address and control password.' },
    { name: 'Sessions', description: 'Pair a phone with a PC and control the session.' },
    { name: 'Remote control', description: 'Snapshots, mouse, keyboard, apps and system power commands.' }
  ],
  security: [{ SessionToken: [] }],
  components: {
    securitySchemes: {
      AdminKey: {
        type: 'http',
        scheme: 'bearer',
        description: 'Server administration. Stored in `data/server.json`. Can register PCs and see all agents.'
      },
      AgentKey: {
        type: 'http',
        scheme: 'bearer',
        description: 'One PC agent. Returned once by POST /api/agents. Can approve/deny its own sessions and read its details.'
      },
      AccountToken: {
        type: 'http',
        scheme: 'bearer',
        description: 'Account session. Returned by POST /api/auth/login or /register. Scoped to the devices owned by that account.'
      },
      SessionToken: {
        type: 'http',
        scheme: 'bearer',
        description: 'One remote-control session. Returned by POST /api/sessions. Grants access only to that session.'
      }
    },
    schemas: {
      Error: {
        type: 'object',
        properties: {
          error: {
            type: 'object',
            properties: {
              code: { type: 'string', example: 'SESSION_NOT_ACTIVE' },
              message: { type: 'string', example: 'The host has not approved this session yet.' },
              details: { type: 'object', additionalProperties: true }
            }
          }
        }
      },
      Health: {
        type: 'object',
        properties: {
          ok: { type: 'boolean', example: true },
          uptimeSeconds: { type: 'number', example: 1234.5 },
          agentsOnline: { type: 'integer', example: 1 },
          sessionsPending: { type: 'integer', example: 0 },
          sessionsActive: { type: 'integer', example: 1 }
        }
      },
      AgentRegistrationRequest: {
        type: 'object',
        required: ['name', 'password'],
        properties: {
          name: { type: 'string', maxLength: 64, example: 'My Desktop' },
          password: {
            type: 'string',
            minLength: 8,
            maxLength: 128,
            description: 'Password the phone must enter to request a session. At least 8 characters.',
            example: 'correct-horse-battery-staple'
          },
          requireApproval: {
            type: 'boolean',
            description: 'If true (default), a person at the PC must approve every connection.',
            example: true
          }
        }
      },
      AgentRegistrationResponse: {
        type: 'object',
        properties: {
          agent: { $ref: '#/components/schemas/Agent' },
          agentKey: {
            type: 'string',
            description: 'Shown only once. Save it in agent/config.json or your secret manager.',
            example: 'ag_1a2b3c4d5e6f7890_xxxxxxxxxxxxxxxxxxxxxxxx'
          },
          formattedAddress: { type: 'string', example: '123 456 789' },
          next: {
            type: 'string',
            example: 'Save agentKey in agent/config.json, then run: npm run agent'
          }
        }
      },
      Agent: {
        type: 'object',
        properties: {
          id: { type: 'string', example: '1a2b3c4d5e6f7890' },
          address: { type: 'string', example: '123456789' },
          name: { type: 'string', example: 'My Desktop' },
          requireApproval: { type: 'boolean', example: true },
          createdAt: { type: 'string', format: 'date-time' },
          lastSeenAt: { type: 'string', format: 'date-time', nullable: true }
        }
      },
      AgentDetail: {
        allOf: [
          { $ref: '#/components/schemas/Agent' },
          {
            type: 'object',
            properties: {
              online: { type: 'boolean', example: true },
              runtime: {
                type: 'object',
                nullable: true,
                properties: {
                  online: { type: 'boolean' },
                  version: { type: 'string', example: '1.0.0' },
                  hostname: { type: 'string', example: 'DESKTOP-ABC' },
                  allowAnyApp: { type: 'boolean', example: false },
                  connectedAt: { type: 'string', format: 'date-time' },
                  stats: {
                    type: 'object',
                    nullable: true,
                    properties: {
                      fps: { type: 'number', example: 14 },
                      kbps: { type: 'number', example: 900 },
                      width: { type: 'integer', example: 1280 },
                      height: { type: 'integer', example: 800 }
                    }
                  },
                  displays: {
                    type: 'array',
                    items: { $ref: '#/components/schemas/Display' }
                  },
                  apps: {
                    type: 'array',
                    items: { $ref: '#/components/schemas/App' }
                  },
                  activeSessionId: { type: 'string', nullable: true }
                }
              }
            }
          }
        ]
      },
      Display: {
        type: 'object',
        properties: {
          index: { type: 'integer', example: 0 },
          width: { type: 'integer', example: 1920 },
          height: { type: 'integer', example: 1080 },
          primary: { type: 'boolean', example: true },
          label: { type: 'string', example: 'Display 1' }
        }
      },
      App: {
        type: 'object',
        properties: {
          id: { type: 'string', example: 'notepad' },
          name: { type: 'string', example: 'Notepad' },
          category: { type: 'string', example: 'Utilities' }
        }
      },
      Account: {
        type: 'object',
        properties: {
          id: { type: 'string', example: 'acct_1a2b3c4d' },
          email: { type: 'string', format: 'email', example: 'you@example.com' },
          name: { type: 'string', example: 'Alex' },
          createdAt: { type: 'string', format: 'date-time' },
          lastLoginAt: { type: 'string', format: 'date-time', nullable: true }
        }
      },
      AuthRequest: {
        type: 'object',
        required: ['email', 'password'],
        properties: {
          email: { type: 'string', format: 'email', example: 'you@example.com' },
          password: { type: 'string', minLength: 8, example: 'a-long-random-password' },
          name: {
            type: 'string',
            maxLength: 64,
            description: 'Display name. Used by /register only.',
            example: 'Alex'
          }
        }
      },
      AuthResponse: {
        type: 'object',
        properties: {
          account: { $ref: '#/components/schemas/Account' },
          devices: { type: 'array', items: { $ref: '#/components/schemas/Device' } },
          token: {
            type: 'string',
            description: 'Account bearer token. Store it in the PC and Android apps; it grants access to this account only.'
          },
          expiresAt: { type: 'string', format: 'date-time' }
        }
      },
      Device: {
        type: 'object',
        properties: {
          id: { type: 'string', example: '9c3a1b2582ad5481' },
          address: { type: 'string', example: '808720150' },
          name: { type: 'string', example: 'Home PC' },
          userId: { type: 'string', nullable: true },
          platform: { type: 'string', example: 'windows' },
          hostname: { type: 'string', nullable: true, example: 'DESKTOP-ABC' },
          appVersion: { type: 'string', nullable: true, example: '1.0.0' },
          requireApproval: { type: 'boolean', example: true },
          createdAt: { type: 'string', format: 'date-time' },
          lastSeenAt: { type: 'string', format: 'date-time', nullable: true },
          online: { type: 'boolean', example: true },
          runtime: { type: 'object', nullable: true, additionalProperties: true }
        }
      },
      DeviceRegistrationRequest: {
        type: 'object',
        properties: {
          name: { type: 'string', maxLength: 64, example: 'Home PC' },
          requireApproval: { type: 'boolean', default: true },
          platform: { type: 'string', example: 'windows' },
          hostname: { type: 'string', example: 'DESKTOP-ABC' },
          appVersion: { type: 'string', example: '1.0.0' }
        }
      },
      DeviceRegistrationResponse: {
        type: 'object',
        properties: {
          device: { $ref: '#/components/schemas/Device' },
          agentKey: {
            type: 'string',
            description: 'Shown only once. The PC app stores it with DPAPI.'
          },
          formattedAddress: { type: 'string', example: '808 720 150' }
        }
      },
      DevicePatchRequest: {
        type: 'object',
        properties: {
          name: { type: 'string', maxLength: 64 },
          requireApproval: { type: 'boolean' }
        }
      },
      DeviceSessionRequest: {
        type: 'object',
        required: ['deviceId'],
        properties: {
          deviceId: { type: 'string', example: '9c3a1b2582ad5481' },
          clientName: { type: 'string', maxLength: 64, example: 'Pixel 9' }
        }
      },
      SessionRequest: {
        type: 'object',
        required: ['address', 'password'],
        description:
          'Legacy address/password flow for admin-registered PCs. Account-owned devices use DeviceSessionRequest instead.',
        properties: {
          address: { type: 'string', example: '123456789', description: 'Nine-digit PC address (spaces accepted).' },
          password: { type: 'string', example: 'correct-horse-battery-staple' },
          clientName: { type: 'string', maxLength: 64, example: 'My phone' }
        }
      },
      SessionCreated: {
        type: 'object',
        properties: {
          sessionId: { type: 'string', example: 'a1b2c3d4e5f6a7b8c9d0' },
          token: {
            type: 'string',
            description: 'Bearer token for this session only. Treat it like a temporary password.',
            example: 'st_a1b2c3d4e5f6a7b8c9d0_xxxxxxxxxxxxxxxxxxxxxxxx'
          },
          status: { type: 'string', enum: ['pending', 'active'], example: 'pending' },
          deviceId: { type: 'string', example: '9c3a1b2582ad5481' },
          address: { type: 'string', example: '123456789' },
          formattedAddress: { type: 'string', example: '123 456 789' },
          agentName: { type: 'string', example: 'My Desktop' },
          approvalRequired: { type: 'boolean', example: true },
          expiresAt: { type: 'string', format: 'date-time' },
          ws: { type: 'string', example: '/ws/client' }
        }
      },
      Session: {
        type: 'object',
        properties: {
          id: { type: 'string', example: 'a1b2c3d4e5f6a7b8c9d0' },
          status: {
            type: 'string',
            enum: ['pending', 'active', 'ended', 'denied'],
            example: 'active'
          },
          address: { type: 'string', example: '123456789' },
          agentName: { type: 'string', example: 'My Desktop' },
          clientName: { type: 'string', example: 'My phone' },
          createdAt: { type: 'string', format: 'date-time' },
          approvedAt: { type: 'string', format: 'date-time', nullable: true },
          endedAt: { type: 'string', format: 'date-time', nullable: true },
          reason: { type: 'string', nullable: true, example: 'disconnected by client' },
          frames: { type: 'integer', example: 421 },
          latestFrame: {
            type: 'object',
            nullable: true,
            properties: {
              seq: { type: 'integer', example: 421 },
              width: { type: 'integer', example: 1280 },
              height: { type: 'integer', example: 800 },
              ts: { type: 'integer', example: 1760000000000 },
              fps: { type: 'number', example: 14.2 }
            }
          }
        }
      },
      DecisionRequest: {
        type: 'object',
        required: ['accept'],
        properties: {
          accept: { type: 'boolean', example: true },
          reason: { type: 'string', example: 'I am at my desk', nullable: true }
        }
      },
      InputCommand: {
        type: 'object',
        required: ['type'],
        description:
          'One input command. Mouse coordinates are normalized 0–1 over the selected monitor (top-left is 0,0). The mobile client sends these over WebSocket; this REST endpoint exists for API practice and automation.',
        properties: {
          type: {
            type: 'string',
            enum: [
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
            ],
            example: 'mouse.click'
          },
          x: { type: 'number', minimum: 0, maximum: 1, description: 'Normalized X (mouse commands).', example: 0.5 },
          y: { type: 'number', minimum: 0, maximum: 1, description: 'Normalized Y (mouse commands).', example: 0.5 },
          button: { type: 'string', enum: ['left', 'right', 'middle'], example: 'left' },
          delta: {
            type: 'integer',
            minimum: -50,
            maximum: 50,
            description: 'Wheel clicks for mouse.scroll. Positive scrolls up.',
            example: -3
          },
          horizontal: { type: 'boolean', description: 'Scroll horizontally instead of vertically.' },
          vk: {
            type: 'integer',
            minimum: 1,
            maximum: 255,
            description: 'Windows virtual-key code. Examples: 13 Enter, 27 Esc, 65 A, 17 Ctrl, 67 C.',
            example: 13
          },
          text: { type: 'string', maxLength: 4096, description: 'Unicode text to type.', example: 'Hello from my phone' },
          vks: {
            type: 'array',
            minItems: 1,
            maxItems: 6,
            items: { type: 'integer', minimum: 1, maximum: 255 },
            description: 'Keys pressed together, e.g. Ctrl+C is [17, 67].',
            example: [17, 67]
          }
        }
      },
      SystemCommand: {
        type: 'object',
        required: ['action', 'confirm'],
        properties: {
          action: {
            type: 'string',
            enum: ['lock', 'sleep', 'shutdown', 'restart', 'logoff', 'cancel-shutdown'],
            example: 'shutdown'
          },
          confirm: {
            type: 'boolean',
            description: 'Must be exactly true. This is deliberately explicit so a destructive call is never an accident.',
            example: true
          },
          delaySeconds: {
            type: 'integer',
            minimum: 0,
            maximum: 300,
            description: 'Grace period for shutdown/restart. Default 30. Cancel with action cancel-shutdown.',
            example: 30
          }
        }
      },
      AppLaunchRequest: {
        type: 'object',
        properties: {
          appId: { type: 'string', description: 'An id from GET /apps.', example: 'notepad' },
          path: {
            type: 'string',
            description: 'Only when the agent config has allowAnyApp: true. Prefer appId.',
            example: 'C:\\Windows\\notepad.exe'
          }
        }
      },
      RealtimeInfo: {
        type: 'object',
        properties: {
          protocolVersion: { type: 'integer', example: 1 },
          agent: {
            type: 'object',
            properties: {
              url: { type: 'string', example: '/ws/agent' },
              authMessage: {
                type: 'object',
                example: { type: 'auth', agentKey: 'ag_...', requireApproval: true }
              }
            }
          },
          viewer: {
            type: 'object',
            properties: {
              url: { type: 'string', example: '/ws/client' },
              authMessage: {
                type: 'object',
                example: { type: 'auth', sessionId: '...', token: 'st_...' }
              },
              frameFormat: {
                type: 'string',
                example: 'uint32LE headerLength | JSON header | JPEG bytes'
              }
            }
          }
        }
      }
    },
    responses: {
      400: errorResponse('Bad request.'),
      401: errorResponse('Authentication required.'),
      403: errorResponse('Forbidden.'),
      404: errorResponse('Not found.'),
      409: errorResponse('Conflict.'),
      429: errorResponse('Rate limited.')
    }
  },
  paths: {
    '/api/health': {
      get: {
        tags: ['Meta'],
        summary: 'Health check',
        security: [],
        responses: {
          200: {
            description: 'Server is alive.',
            content: { 'application/json': { schema: { $ref: '#/components/schemas/Health' } } }
          }
        }
      }
    },
    '/api/info': {
      get: {
        tags: ['Meta'],
        summary: 'API and WebSocket discovery',
        description: 'Public metadata: versions, docs paths, realtime endpoints and the message protocol.',
        security: [],
        responses: {
          200: {
            description: 'Server information.',
            content: { 'application/json': { schema: { $ref: '#/components/schemas/RealtimeInfo' } } }
          }
        }
      }
    },
    '/api/auth/register': {
      post: {
        tags: ['Accounts'],
        summary: 'Create an account',
        description:
          'Creates an account for the native PC and Android apps. Returns the account token plus any devices the account already owns.',
        security: [],
        requestBody: {
          required: true,
          content: {
            'application/json': { schema: { $ref: '#/components/schemas/AuthRequest' } }
          }
        },
        responses: {
          201: {
            description: 'Account created.',
            content: {
              'application/json': { schema: { $ref: '#/components/schemas/AuthResponse' } }
            }
          },
          400: problemResponses[400],
          429: problemResponses[429]
        }
      }
    },
    '/api/auth/login': {
      post: {
        tags: ['Accounts'],
        summary: 'Sign in',
        description: 'Returns a 30-day account token. Use the same account on the PC and Android apps.',
        security: [],
        requestBody: {
          required: true,
          content: {
            'application/json': { schema: { $ref: '#/components/schemas/AuthRequest' } }
          }
        },
        responses: {
          200: {
            description: 'Signed in.',
            content: {
              'application/json': { schema: { $ref: '#/components/schemas/AuthResponse' } }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401],
          429: problemResponses[429]
        }
      }
    },
    '/api/auth/me': {
      get: {
        tags: ['Accounts'],
        summary: 'Current account and devices',
        security: security('AccountToken'),
        responses: {
          200: {
            description: 'The signed-in account.',
            content: {
              'application/json': { schema: { $ref: '#/components/schemas/AuthResponse' } }
            }
          },
          401: problemResponses[401]
        }
      }
    },
    '/api/auth/logout': {
      post: {
        tags: ['Accounts'],
        summary: 'Sign out everywhere',
        description: 'Increments the account token version, invalidating all previously issued tokens.',
        security: security('AccountToken'),
        responses: {
          200: {
            description: 'Signed out.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: { ok: { type: 'boolean', example: true } }
                }
              }
            }
          },
          401: problemResponses[401]
        }
      }
    },
    '/api/devices': {
      get: {
        tags: ['Devices'],
        summary: 'List the account devices',
        description: 'Only devices registered by the signed-in account are returned, with live runtime details when online.',
        security: security('AccountToken'),
        responses: {
          200: {
            description: 'Devices owned by the account.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    devices: { type: 'array', items: { $ref: '#/components/schemas/Device' } }
                  }
                }
              }
            }
          },
          401: problemResponses[401]
        }
      },
      post: {
        tags: ['Devices'],
        summary: 'Register this PC',
        description:
          'Creates a device owned by the signed-in account and returns its agent key once. The PC app calls this after sign-in.',
        security: security('AccountToken'),
        requestBody: {
          required: true,
          content: {
            'application/json': { schema: { $ref: '#/components/schemas/DeviceRegistrationRequest' } }
          }
        },
        responses: {
          201: {
            description: 'Device registered.',
            content: {
              'application/json': {
                schema: { $ref: '#/components/schemas/DeviceRegistrationResponse' }
              }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401]
        }
      }
    },
    '/api/devices/{deviceId}': {
      parameters: [
        {
          name: 'deviceId',
          in: 'path',
          required: true,
          schema: { type: 'string' },
          description: 'Device id (or legacy nine-digit address).'
        }
      ],
      get: {
        tags: ['Devices'],
        summary: 'Get one device',
        description: 'Account owners, the device itself with its agent key, and the admin can read this.',
        security: security('AccountToken', 'AgentKey', 'AdminKey'),
        responses: {
          200: {
            description: 'Device state and any current session.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    device: { $ref: '#/components/schemas/Device' },
                    currentSession: { $ref: '#/components/schemas/Session', nullable: true }
                  }
                }
              }
            }
          },
          401: problemResponses[401],
          403: problemResponses[403],
          404: problemResponses[404]
        }
      },
      patch: {
        tags: ['Devices'],
        summary: 'Rename or change approval',
        description: 'Account owners can update their devices; an agent can update only itself.',
        security: security('AccountToken', 'AgentKey', 'AdminKey'),
        requestBody: {
          required: true,
          content: {
            'application/json': { schema: { $ref: '#/components/schemas/DevicePatchRequest' } }
          }
        },
        responses: {
          200: {
            description: 'Updated device.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: { device: { $ref: '#/components/schemas/Device' } }
                }
              }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401],
          403: problemResponses[403],
          404: problemResponses[404]
        }
      },
      delete: {
        tags: ['Devices'],
        summary: 'Remove a device',
        description:
          'Signs the device out, ends its pending or active session, and removes it from the relay. Requires the owner account or admin.',
        security: security('AccountToken', 'AdminKey'),
        responses: {
          204: { description: 'Device removed.' },
          401: problemResponses[401],
          403: problemResponses[403],
          404: problemResponses[404]
        }
      }
    },
    '/api/agents': {
      get: {
        tags: ['Agents'],
        summary: 'List all PCs',
        description: 'Admin only. Live agents include a runtime block; offline agents only show stored details.',
        security: security('AdminKey'),
        responses: {
          200: {
            description: 'All registered agents.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: { agents: { type: 'array', items: { $ref: '#/components/schemas/AgentDetail' } } }
                }
              }
            }
          },
          401: problemResponses[401]
        }
      },
      post: {
        tags: ['Agents'],
        summary: 'Register a PC',
        description:
          'Creates a nine-digit address and a one-time agent key. Save the key in agent/config.json. This does not start the agent; run `npm run agent` on the PC afterward.',
        security: security('AdminKey'),
        requestBody: {
          required: true,
          content: {
            'application/json': {
              schema: { $ref: '#/components/schemas/AgentRegistrationRequest' },
              examples: {
                approval: {
                  summary: 'Ask a person at the PC before every connection',
                  value: {
                    name: 'My Desktop',
                    password: 'correct-horse-battery-staple',
                    requireApproval: true
                  }
                },
                unattended: {
                  summary: 'Auto-approve (unattended PC)',
                  value: {
                    name: 'Living room PC',
                    password: 'another-long-password',
                    requireApproval: false
                  }
                }
              }
            }
          }
        },
        responses: {
          201: {
            description: 'PC registered.',
            content: {
              'application/json': { schema: { $ref: '#/components/schemas/AgentRegistrationResponse' } }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401]
        }
      }
    },
    '/api/agents/{address}': {
      parameters: [
        {
          name: 'address',
          in: 'path',
          required: true,
          schema: { type: 'string', example: '123456789' }
        }
      ],
      get: {
        tags: ['Agents'],
        summary: 'Get one PC',
        description: 'Admin or that agent\'s own key. Includes live displays, app allowlist and capture stats when online.',
        security: security('AdminKey', 'AgentKey'),
        responses: {
          200: {
            description: 'PC details.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: { agent: { $ref: '#/components/schemas/AgentDetail' } }
                }
              }
            }
          },
          401: problemResponses[401],
          404: problemResponses[404]
        }
      },
      patch: {
        tags: ['Agents'],
        summary: 'Update name, approval mode or password',
        description:
          'Admin or the owning agent. Password changes take effect for the next connection request. An active session is unaffected.',
        security: security('AdminKey', 'AgentKey'),
        requestBody: {
          required: true,
          content: {
            'application/json': {
              schema: {
                type: 'object',
                properties: {
                  name: { type: 'string', maxLength: 64, example: 'Office PC' },
                  requireApproval: { type: 'boolean', example: true },
                  password: { type: 'string', minLength: 8, example: 'a-brand-new-long-password' }
                }
              }
            }
          }
        },
        responses: {
          200: {
            description: 'Updated agent.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: { agent: { $ref: '#/components/schemas/Agent' } }
                }
              }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401],
          404: problemResponses[404]
        }
      },
      delete: {
        tags: ['Agents'],
        summary: 'Remove a PC',
        description: 'Admin only. Disconnects the agent, ends its sessions and deletes the address permanently.',
        security: security('AdminKey'),
        responses: {
          204: { description: 'PC removed.' },
          401: problemResponses[401],
          404: problemResponses[404]
        }
      }
    },
    '/api/sessions': {
      get: {
        tags: ['Sessions'],
        summary: 'List the account sessions',
        description: 'Pending and active sessions for devices owned by the account, or sessions the account joined.',
        security: security('AccountToken'),
        responses: {
          200: {
            description: 'Current sessions.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    sessions: { type: 'array', items: { $ref: '#/components/schemas/Session' } }
                  }
                }
              }
            }
          },
          401: problemResponses[401]
        }
      },
      post: {
        tags: ['Sessions'],
        summary: 'Request a remote-control session',
        description:
          'Signed-in clients pass a deviceId owned by the account. The legacy address/password flow still works for admin-registered devices. The PC asks its user to approve unless approval is disabled.',
        security: [],
        requestBody: {
          required: true,
          content: {
            'application/json': {
              schema: {
                oneOf: [
                  { $ref: '#/components/schemas/DeviceSessionRequest' },
                  { $ref: '#/components/schemas/SessionRequest' }
                ]
              },
              examples: {
                accountDevice: {
                  summary: 'Account-owned device',
                  value: { deviceId: '9c3a1b2582ad5481', clientName: 'Pixel 9' }
                },
                legacy: {
                  summary: 'Legacy address + password',
                  value: {
                    address: '123456789',
                    password: 'correct-horse-battery-staple',
                    clientName: 'My phone'
                  }
                }
              }
            }
          }
        },
        responses: {
          201: {
            description: 'Session created.',
            content: {
              'application/json': { schema: { $ref: '#/components/schemas/SessionCreated' } }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401],
          403: problemResponses[403],
          404: problemResponses[404],
          409: problemResponses[409],
          429: problemResponses[429],
          503: errorResponse('The PC agent is not connected.')
        }
      }
    },
    '/api/sessions/{sessionId}': {
      parameters: [
        {
          name: 'sessionId',
          in: 'path',
          required: true,
          schema: { type: 'string', example: 'a1b2c3d4e5f6a7b8c9d0' }
        }
      ],
      get: {
        tags: ['Sessions'],
        summary: 'Session status',
        description: 'Any participant: the viewer session token, the owning agent key, or the admin key.',
        security: security('SessionToken', 'AgentKey', 'AdminKey'),
        responses: {
          200: {
            description: 'Current session state.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: { session: { $ref: '#/components/schemas/Session' } }
                }
              }
            }
          },
          401: problemResponses[401],
          404: problemResponses[404]
        }
      },
      delete: {
        tags: ['Sessions'],
        summary: 'End a session',
        description: 'Kills screen sharing immediately. The PC agent releases any held mouse buttons and keys.',
        security: security('SessionToken', 'AgentKey', 'AdminKey'),
        responses: {
          200: {
            description: 'Session ended.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    ended: { type: 'boolean' },
                    session: { $ref: '#/components/schemas/Session' }
                  }
                }
              }
            }
          },
          401: problemResponses[401],
          404: problemResponses[404]
        }
      }
    },
    '/api/sessions/{sessionId}/decision': {
      parameters: [
        {
          name: 'sessionId',
          in: 'path',
          required: true,
          schema: { type: 'string' }
        }
      ],
      post: {
        tags: ['Sessions'],
        summary: 'Approve or deny a pending session',
        description:
          'Host-side action. A session token cannot approve itself; use the owning AgentKey (or AdminKey). The PC app or agent console asks the person at the PC when approval is enabled.',
        security: security('AgentKey', 'AdminKey'),
        requestBody: {
          required: true,
          content: {
            'application/json': {
              schema: { $ref: '#/components/schemas/DecisionRequest' },
              examples: {
                approve: { summary: 'Accept the connection', value: { accept: true, reason: 'I am at my desk' } },
                deny: { summary: 'Reject the connection', value: { accept: false, reason: 'Not now' } }
              }
            }
          }
        },
        responses: {
          200: {
            description: 'Decision applied.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    session: { $ref: '#/components/schemas/Session' },
                    decision: { type: 'string', enum: ['approved', 'denied'] }
                  }
                }
              }
            }
          },
          401: problemResponses[401],
          403: problemResponses[403],
          404: problemResponses[404],
          409: problemResponses[409]
        }
      }
    },
    '/api/sessions/{sessionId}/snapshot': {
      parameters: [
        {
          name: 'sessionId',
          in: 'path',
          required: true,
          schema: { type: 'string' }
        }
      ],
      get: {
        tags: ['Remote control'],
        summary: 'Latest screen as JPEG',
        description:
          'Returns the most recent frame captured by the PC. Poll it while testing without a realtime WebSocket. Requires an active session and at least one captured frame.',
        security: security('SessionToken', 'AgentKey', 'AdminKey'),
        responses: {
          200: {
            description: 'JPEG image of the selected monitor.',
            headers: {
              'X-Frame-Seq': { schema: { type: 'integer' }, description: 'Frame sequence number.' },
              'X-Frame-Timestamp': { schema: { type: 'integer' }, description: 'Capture time, Unix ms.' }
            },
            content: { 'image/jpeg': { schema: { type: 'string', format: 'binary' } } }
          },
          401: problemResponses[401],
          404: problemResponses[404],
          409: problemResponses[409],
          503: errorResponse('No frame has been captured yet.')
        }
      }
    },
    '/api/sessions/{sessionId}/input': {
      parameters: [
        {
          name: 'sessionId',
          in: 'path',
          required: true,
          schema: { type: 'string' }
        }
      ],
      post: {
        tags: ['Remote control'],
        summary: 'Send one input command',
        description:
          'Mouse, keyboard or text input over HTTP. Returns as soon as the command is relayed to the PC; it is asynchronous. Perfect for learning the protocol in Swagger; the Android app uses the lower-latency WebSocket path.',
        security: security('SessionToken', 'AgentKey', 'AdminKey'),
        requestBody: {
          required: true,
          content: {
            'application/json': {
              schema: { $ref: '#/components/schemas/InputCommand' },
              examples: {
                move: { summary: 'Move mouse to the center', value: { type: 'mouse.move', x: 0.5, y: 0.5 } },
                click: {
                  summary: 'Left-click at 25%, 40%',
                  value: { type: 'mouse.click', x: 0.25, y: 0.4, button: 'left' }
                },
                scroll: {
                  summary: 'Scroll down three clicks',
                  value: { type: 'mouse.scroll', x: 0.5, y: 0.5, delta: -3 }
                },
                type: { summary: 'Type some text', value: { type: 'text', text: 'Hello from my phone' } },
                enter: { summary: 'Press Enter', value: { type: 'key.press', vk: 13 } },
                copy: { summary: 'Ctrl+C', value: { type: 'hotkey', vks: [17, 67] } }
              }
            }
          }
        },
        responses: {
          202: {
            description: 'Input relayed to the PC.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: { queued: { type: 'boolean', example: true } }
                }
              }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401],
          409: problemResponses[409],
          503: errorResponse('The PC agent is offline.')
        }
      }
    },
    '/api/sessions/{sessionId}/system': {
      parameters: [
        {
          name: 'sessionId',
          in: 'path',
          required: true,
          schema: { type: 'string' }
        }
      ],
      post: {
        tags: ['Remote control'],
        summary: 'Lock, sleep, restart or shut down the PC',
        description:
          'Destructive command with a mandatory explicit confirm. Shutdown and restart wait delaySeconds (default 30), so cancel-shutdown can still abort them. The agent refuses system commands in dry-run mode.',
        security: security('SessionToken', 'AgentKey', 'AdminKey'),
        requestBody: {
          required: true,
          content: {
            'application/json': {
              schema: { $ref: '#/components/schemas/SystemCommand' },
              examples: {
                lock: { summary: 'Lock Windows', value: { action: 'lock', confirm: true } },
                shutdown: { summary: 'Shut down after 30 seconds', value: { action: 'shutdown', confirm: true, delaySeconds: 30 } },
                cancel: { summary: 'Cancel a pending shutdown', value: { action: 'cancel-shutdown', confirm: true } }
              }
            }
          }
        },
        responses: {
          202: {
            description: 'Command relayed to the PC.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    queued: { type: 'boolean' },
                    action: { type: 'string' },
                    delaySeconds: { type: 'integer' }
                  }
                }
              }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401],
          409: problemResponses[409],
          503: errorResponse('The PC agent is offline.')
        }
      }
    },
    '/api/sessions/{sessionId}/apps': {
      parameters: [
        {
          name: 'sessionId',
          in: 'path',
          required: true,
          schema: { type: 'string' }
        }
      ],
      get: {
        tags: ['Remote control'],
        summary: 'List launchable apps',
        description:
          'Start-menu shortcuts discovered on the PC plus the built-in allowlist. Launch by id; paths are intentionally not exposed to the phone.',
        security: security('SessionToken', 'AgentKey', 'AdminKey'),
        responses: {
          200: {
            description: 'Apps available on the PC.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    apps: { type: 'array', items: { $ref: '#/components/schemas/App' } }
                  }
                }
              }
            }
          },
          401: problemResponses[401],
          404: problemResponses[404],
          409: problemResponses[409]
        }
      }
    },
    '/api/sessions/{sessionId}/apps/launch': {
      parameters: [
        {
          name: 'sessionId',
          in: 'path',
          required: true,
          schema: { type: 'string' }
        }
      ],
      post: {
        tags: ['Remote control'],
        summary: 'Launch an app on the PC',
        description:
          'Starts an allowlisted app or a Start-menu shortcut. Requires an active session. The app starts in the interactive desktop session of the agent.',
        security: security('SessionToken', 'AgentKey', 'AdminKey'),
        requestBody: {
          required: true,
          content: {
            'application/json': {
              schema: { $ref: '#/components/schemas/AppLaunchRequest' },
              example: { appId: 'notepad' }
            }
          }
        },
        responses: {
          202: {
            description: 'Launch relayed.',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    queued: { type: 'boolean' },
                    app: {
                      type: 'object',
                      properties: { id: { type: 'string' }, name: { type: 'string' } }
                    }
                  }
                }
              }
            }
          },
          400: problemResponses[400],
          401: problemResponses[401],
          403: problemResponses[403],
          404: errorResponse('App is not in the allowlist.'),
          409: problemResponses[409]
        }
      }
    }
  }
};
