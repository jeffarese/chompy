// Transient stdio client, run only inside a dedicated Rex block or hc channel.
// No listener, installed files, bridge token on the phone, or agent fallback.
// The installed Herdr modules own adapter choices, settings and diff semantics.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const home = require('node:os').homedir();
const execFile = require('node:util').promisify(require('node:child_process').execFile);
const app = process.env.HERDR_APP_HOME || path.join(home, '.config/herdr-app');
const mod = file => require(path.join(app, 'mods/acp-chat', file));
const bin = file => path.join(home, '.local/bin', file);
const pick = (obj, keys) => Object.fromEntries(keys.split(' ').map(key => [key, obj[key]]));
const relay = message => {
  const json = JSON.stringify(message);
  if (Buffer.byteLength(json) > 24 * 1024 * 1024) return fail('This chat is too large to open on mobile.');
  process.stdout.write('\nACP1 ' + json + '\n');
};
const fail = error => relay({type: 'unavailable', error});
let bridge, models, diff, config, agents, socket, current, options, lastControls;
const assets = new Set();
const previews = new Map();
let ownerId, mirror, remoteMachine;

function settings() {
  let shared;
  try {
    shared = JSON.parse(fs.readFileSync(path.join(app, 'shared.json'), 'utf8'));
  } catch (e) {
    if (e.code !== 'ENOENT') throw e;
  }
  return config.settingsOf(shared?.[config.SETTINGS_KEY]);
}

async function start() {
  if (bridge) return;
  for (const name of ['herdr-acp', 'herdr-acp-bridge']) fs.accessSync(bin(name), fs.constants.X_OK);
  config = mod('config.js');
  models = mod('models.js');
  diff = mod('diff.js');
  if (typeof WebSocket !== 'function' || typeof models.planningToggle !== 'function' ||
      typeof diff.computeUnifiedDiff !== 'function') return fail('Update Herdr ACP and Node on this machine.');
  if (!settings().enabled) return fail('ACP is turned off in Herdr settings.');
  const result = await execFile(bin('herdr-acp-bridge'), ['ensure'], {timeout: 22000, maxBuffer: 32768});
  const info = JSON.parse(result.stdout);
  if (info.host !== '127.0.0.1' || !Number.isInteger(info.port) || info.port < 1 || info.port > 65535 ||
      !info.token || !info.streamCreate || !info.liveDiscovery || !/^1\.(?:[4-9]|\d{2,})\./.test(info.version)) {
    return fail('This machine needs Herdr ACP 1.4 or newer.');
  }
  bridge = info;
  await directory();
}

async function api(route, body) {
  const response = await fetch('http://127.0.0.1:' + bridge.port + '/api/' + route, {
    headers: {'x-herdr-acp-token': bridge.token, 'content-type': 'application/json'},
    method: body ? 'POST' : 'GET', body: body && JSON.stringify(body),
    signal: AbortSignal.timeout(20000), redirect: 'error',
  });
  if (!response.ok) throw Object.assign(Error('Bridge request failed'), {status: response.status});
  return response.json();
}

// A remote Herdr tab is a view of an existing chat. Discover it from the
// connected layout without starting an agent or opening an SSH stream per tab.
// Only this process can turn a listed opaque ID back into a mirror destination.
async function remotePanes(cfg, call = layoutCall) {
  const {machines} = await call('machine.list', {});
  const direct = machines.filter(m => m.name && m.target && m.state === 'connected' && !m.via && !m.temporary);
  const groups = await Promise.all(direct.map(async ({name: machine}) => {
    try {
      const {value} = await call('doc.get', {name:'herdr-app', on:machine});
      const rows = [];
      for (const space of value?.spaces || []) for (const tab of space.tabs || []) {
        const stack = [tab.root];
        while (stack.length) {
          const node = stack.pop();
          if (Array.isArray(node?.children)) stack.push(...node.children);
          if (node?.content?.mod !== 'acp-chat') continue;
          const p = node.content.props || {};
          if (typeof node.id !== 'string' || !node.id || node.id.includes('/') || !p.agent ||
              (p.mode && p.mode !== 'chat') || p.machine || cfg.agents[p.agent] === false) continue;
          const session = typeof p.sessionId === 'string' ? p.sessionId : '';
          const id = 'mirror_' + require('node:crypto').createHash('sha256')
            .update(JSON.stringify([machine, node.id, session])).digest('hex');
          rows.push({id, agentId:p.agent, machine, pane:node.id, session,
            title:tab.name || p.agent, cwd:p.cwd || '', mirrored:true});
        }
      }
      return rows;
    } catch { return []; } // A single offline machine must not hide the rest.
  }));
  return groups.flat();
}

let mirrors = new Map(), remoteSessions = [], listing = 0;
async function directory() {
  const cfg = settings();
  if (!cfg.enabled) return fail('ACP is turned off in Herdr settings.');
  const revision = ++listing;
  const [discovery, list, panes] = await Promise.all([api('agents'), api('sessions'),
    bridge.remotePanes ? remotePanes(cfg).catch(() => []) : []]);
  if (revision !== listing) return;
  agents = discovery.agents.filter(a => a.installed && cfg.agents[a.id] !== false)
    .map(a => pick(a, 'id name accent lazy'));
  const visible = s => s.machine ? cfg.agents[s.agentId] !== false : agents.some(a => a.id === s.agentId);
  const summary = s => pick(s, 'id acpSessionId agentId agentName cwd title updatedAt turnCount resumed status activity disconnected model machine mirrored');
  remoteSessions = [...list.sessions, ...list.history].filter(s => s.machine && visible(s));
  mirrors = new Map(panes.map(p => [p.id, p]));
  const sessions = [...list.sessions.filter(visible), ...mirrors.values()].map(summary);
  relay({type: 'directory', home, agents, version: bridge.version,
    settings: pick(cfg, 'defaultAgent chatStyle surface splashStyle motion showLinks showImages showTimings foldWork foldThinking editsView questionPreviews autoScroll spacing accent keepWarm questionStyle'),
    sessions, history: list.history.filter(visible).map(summary)});
}

function folder(value) {
  const cwd = !value || value === '~' ? home : value.startsWith('~/') ? path.join(home, value.slice(2)) : value;
  if (!path.isAbsolute(cwd) || !fs.statSync(cwd).isDirectory()) throw Error('Folder unavailable');
  return cwd;
}

// Derive choices from the very same catalog as the desktop. Preserve actual
// IDs (including provider and effort variants) separately from display names.
function controls() {
  const c = models.buildModelCatalog(options);
  const list = [];
  const control = (label, currentValue, id, choices, type = 'config') => {
    if (choices?.length) list.push({label, currentValue, id, choices, type});
  };
  const model = c.modelConfigId || null;
  if (c.hasModels) control('Model', c.currentRow?.primaryId || c.currentModelId, model,
    c.allRows.map(r => ({value: r.primaryId, name: r.displayName, description: r.description,
      group: r.provider || r.vendor, older: r.isOlder && !r.isCurrent})), model ? 'config' : 'model');
  const efforts = c.currentRow?.efforts;
  if (efforts?.length) {
    const encoded = efforts.some(e => e.modelId);
    const chosen = efforts.find(e => e.level === c.currentEffort);
    control('Effort', encoded ? c.currentModelId : chosen?.configValue, encoded ? model : c.effortConfigId,
      efforts.map(e => ({name: e.level, value: e.modelId ?? e.configValue})), encoded && !model ? 'model' : 'config');
  }
  const modes = models.sessionModes(options);
  if (modes) control('Mode', modes.currentModeId, modes.configId,
    modes.availableModes?.map(m => ({value: m.id, name: m.name || m.id, description: m.description})),
    modes.configId ? 'config' : 'mode');
  const plan = models.planningToggle(options);
  if (plan) control('Plan', plan.active ? 'plan' : 'default', plan.configId,
    [{value: 'default', name: 'Default'}, {value: 'plan', name: 'Plan'}], 'plan');
  for (const o of options.configOptions || []) {
    if (!o?.id || list.some(c => c.id === o.id)) continue;
    const choices = o.type === 'boolean' ? [{value: true, name: 'On'}, {value: false, name: 'Off'}]
      : models.flattenConfigOptions(o).map(v => ({...v, value: v.id}));
    control(o.name || o.id, o.currentValue, o.id, choices);
  }
  return list;
}

function renderFields(fields) {
  delete fields.stderrTail;
  delete fields.agentCapabilities;
  delete fields.agentInfo;
  let changed = false;
  for (const key of ['configOptions', 'modes', 'models']) {
    if (key in fields) {
      options[key] = fields[key];
      delete fields[key];
      changed = true;
    }
  }
  if (changed) {
    const next = controls();
    const key = JSON.stringify(next);
    if (key !== lastControls) fields.controls = next;
    lastControls = key;
  }
  for (const item of fields.items || []) {
    for (const image of [...item.media || [], ...(item.attachments || []).map(a => a.preview)]) {
      if (image?.asset) assets.add(image.asset);
    }
    if (!item.diffs?.length) continue;
    item.diffs = item.diffs.map(d => {
      const result = pick(d, 'path added removed');
      const chars = (d.oldText?.length || 0) + (d.newText?.length || 0);
      if (chars > 1500000) return {...result, truncated: true};
      const {hunks} = diff.computeUnifiedDiff(d.oldText, d.newText);
      const lines = hunks.flatMap(h => h.lines);
      return {...result, lines: lines.slice(0, 2500), truncated: lines.length > 2500};
    });
  }
}

function detach() {
  const previous = socket;
  socket = current = lastControls = null;
  ownerId = mirror = remoteMachine = null;
  assets.clear();
  for (const finish of previews.values()) finish(null);
  previews.clear();
  previous?.close();
}

// hc runs on the machine that owns this conversation. Use its versioned
// layout API to append one tab without changing focus or creating a shell.
function layoutCall(method, params) {
  const request = (id, method, params) => JSON.stringify({jsonrpc:'2.0', id, method, params}) + '\n';
  return new Promise((resolve, reject) => {
    const child = require('node:child_process').execFile('hc', ['connect'], {
      timeout: 5000, maxBuffer: 3 * 1024 * 1024,
    }, (error, stdout) => {
      if (error) return reject(error);
      try {
        const response = stdout.trim().split('\n').map(line => JSON.parse(line)).find(r => r.id === 2);
        if (!response || response.error) return reject(response?.error || Error('Layout unavailable'));
        resolve(response.result);
      } catch (e) { reject(e); }
    });
    child.stdin.on('error', reject);
    child.stdin.end(request(1, 'hello', {generation:1, framed:false, features:[]}) + request(2, method, params));
  });
}

async function placeChat(spaceName, session, call = layoutCall) {
  if (!['Flock', 'Chompy'].includes(spaceName)) return;
  const uuid = () => require('node:crypto').randomUUID().replaceAll('-', '');
  const tabId = 'tb' + uuid();
  const props = {mode:'chat', agent:session.agentId, cwd:session.cwd, sessionId:session.id,
    resumeAcpId:session.acpSessionId, mobile:true};
  const pane = {id:'p' + uuid(), type:'block', content:{mod:'acp-chat', props}};
  const tab = {id:tabId, name:session.agentName || session.agentId, root:{id:tabId, type:'row', children:[pane]}};
  const name = 'herdr-app';
  for (let attempt = 0; attempt < 4; attempt++) {
    const {value, version} = await call('doc.get', {name});
    const layout = value ?? {spaces:[]};
    if (!Array.isArray(layout.spaces) || !Number.isSafeInteger(version)) throw Error('Unsupported layout');
    let space = layout.spaces.find(s => s.name === spaceName);
    if (!space) {
      space = {id:'sp' + uuid(), name:spaceName, folder:session.cwd, tabs:[]};
      layout.spaces.push(space);
    }
    if (space.tabs.some(t => t.root?.children?.some(p => p.content?.props?.sessionId === session.id))) return;
    space.tabs.push(tab);
    try {
      await call('doc.set', {name, version, value:layout});
      return;
    } catch (e) {
      if (e.data?.kind !== 'conflict' && e.message !== 'conflict') throw e;
    }
  }
  throw Error('Layout busy');
}

function open(msg) {
  detach();
  const id = msg.sessionId;
  const cfg = settings();
  if (!cfg.enabled) return fail('ACP is turned off in Herdr settings.');
  const pane = mirrors.get(id);
  const remote = msg.machine && !pane && remoteSessions.find(s => s.machine === msg.machine &&
    s.agentId === msg.agent && (msg.create
      ? msg.resumeAcpId && s.acpSessionId === msg.resumeAcpId && s.cwd === msg.cwd
      : s.id === id));
  if (!/^[\w.-]{1,128}$/.test(id) || cfg.agents[msg.agent] === false ||
      (pane ? msg.create || pane.agentId !== msg.agent || pane.machine !== msg.machine
        : id.startsWith('mirror_') || (msg.machine ? !remote : !agents.some(a => a.id === msg.agent)))) {
    return relay({type: 'gone', sessionId: id});
  }
  const params = msg.create && (remote
    ? {agent:remote.agentId, machine:remote.machine, cwd:remote.cwd, resumeAcpId:remote.acpSessionId}
    : {agent:msg.agent, cwd:folder(msg.cwd), resumeAcpId:msg.resumeAcpId || null});
  const pin = params && !params.resumeAcpId && cfg.preferredModels[msg.agent];
  const query = new URLSearchParams({token: bridge.token, compact: '1', toolOffsets: '1'});
  if (pane) {
    query.set('mirror', pane.machine);
    query.set('pane', pane.pane);
    if (pane.session) query.set('session', pane.session);
  } else query.set('session', id);
  if (params) query.set('create', '1');
  const ws = new WebSocket('ws://127.0.0.1:' + bridge.port + '/ws?' + query);
  socket = ws;
  options = {};
  // Use Herdr's exact adapter IDs for fresh sessions only. Apply each change
  // in order and wait for its ack before enabling Send. Never pin a mode.
  const initial = [];
  const applyNext = () => {
    if (initial.length) {
      ws.send(JSON.stringify({...initial[0], sessionId: id, commandId: 'initial'}));
    } else relay({type: 'configured', sessionId: id});
  };
  ws.onopen = () => {
    if (socket === ws && params) ws.send(JSON.stringify({type: 'create', params}));
  };
  ws.onmessage = event => {
    if (socket !== ws) return;
    try {
      const data = JSON.parse(event.data);
      if (previews.has(data.commandId) && ['ack', 'error'].includes(data.type)) {
        previews.get(data.commandId)(data.type === 'ack' && data.preview?.asset);
        return;
      }
      if (initial.length && data.commandId === 'initial') {
        if (data.type === 'ack') {
          initial.shift();
          applyNext();
        } else {
          initial.length = 0;
          relay({type: 'configured', sessionId: id, error: 'Check the model. Couldn’t apply Herdr’s pinned choice.'});
        }
        return;
      }
      if (data.type === 'hello') {
        const s = data.session;
        if (!s?.id || s.agentId !== msg.agent || !data.commandAcks ||
            (pane ? s.machine || (msg.ownerSessionId && msg.ownerSessionId !== s.id)
              : s.id !== id || (s.machine || '') !== (msg.machine || ''))) {
          detach();
          return relay({type: 'gone', sessionId: id});
        }
        ownerId = s.id;
        mirror = pane;
        remoteMachine = pane?.machine || s.machine;
        current = id;
        delete data.sessions;
        if (params && !params.resumeAcpId && msg.spaceName) {
          placeChat(msg.spaceName, s).catch(() => {
            if (socket === ws) relay({type:'placement', sessionId:id, error:'Chat opened. Couldn’t add its desktop tab.'});
          });
        }
        if (pin && !s.resumed && !s.turnCount && !s.disconnected) {
          const choice = models.preferenceChoice(s, pin);
          if (!choice) data.warning = 'Herdr’s pinned model is unavailable. Check the model before sending.';
          if (choice?.modelId && choice.modelId !== s.models?.currentModelId) {
            initial.push({type: 'model', modelId: choice.modelId});
          }
          for (const [configId, value] of Object.entries(choice?.configs || {})) {
            if (s.configOptions?.some(c => c.id === configId && c.currentValue !== value)) {
              initial.push({type: 'config', configId, value});
            }
          }
          data.initializing = initial.length > 0;
        }
      } else if (data.type === 'error') {
        data.sessionId = id;
        data.error = String(data.error || 'Request failed').split(bridge.token).join('[redacted]').slice(0, 500);
      } else if (!current || data.sessionId !== ownerId) return;
      const fields = data.session || data.delta || data.snapshot;
      if (pane && ownerId) {
        if (fields?.id && fields.id !== ownerId) return;
        data.sessionId = id;
        if (fields) Object.assign(fields, {id, machine:pane.machine, mirrored:true, ownerSessionId:ownerId});
      }
      // The phone derives its own summary from the ordered session fields.
      delete data.summary;
      if (fields) renderFields(fields);
      relay(data);
      if (data.type === 'hello' && initial.length) applyNext();
    } catch { fail('Unable to read this ACP session.'); }
  };
  ws.onclose = ws.onerror = () => {
    if (socket !== ws) return;
    detach();
    relay({type: 'dropped', sessionId: id});
  };
}

async function linkedImage(uri) {
  if (typeof uri !== 'string' || uri.length > 4096) throw Error();
  try {
    return await api('sessions/' + encodeURIComponent(current) + '/preview', {uri});
  } catch (error) {
    // The Mac can have the new CLI installed while a live conversation
    // still uses the previous daemon. Keep the same temporary-file rules.
    if (bridge.temporaryImagePreviews || error.status !== 400 || !/^(?:file:|\/)/i.test(uri)) throw error;
    const result = await execFile(bin('herdr-acp-bridge'), ['preview-temp', uri], {timeout: 4000, maxBuffer: 32768});
    return JSON.parse(result.stdout);
  }
}

// Only the owner can resolve a link or an asset from its transcript. The
// mirror validates and caches the image locally before returning an asset.
function remotePreview(msg) {
  if (previews.size >= 4) throw Error();
  const commandId = 'preview_' + require('node:crypto').randomUUID();
  return new Promise((resolve, reject) => {
    const finish = asset => {
      clearTimeout(timer);
      previews.delete(commandId);
      if (asset) resolve(asset);
      else reject(Error('Preview unavailable'));
    };
    const timer = setTimeout(() => finish(null), 15000);
    previews.set(commandId, finish);
    try {
      socket.send(JSON.stringify({type:'preview', commandId, sessionId:ownerId,
        ...msg.uri ? {uri:msg.uri} : {asset:msg.asset}}));
    } catch { finish(null); }
  });
}

async function image(msg) {
  const source = socket;
  try {
    let asset = msg.asset;
    if (!msg.uri && !assets.has(asset)) throw Error();
    if (mirror) asset = await remotePreview(msg);
    else if (msg.uri) {
      if (remoteMachine) throw Error();
      const result = await linkedImage(msg.uri);
      asset = result.preview.asset;
    }
    if (socket !== source) return;
    if (!/^data\/acp-previews\/[a-f0-9]{64}\.(png|jpeg|gif|webp)$/.test(asset)) throw Error();
    const file = path.join(app, asset);
    const stat = fs.lstatSync(file);
    if (!stat.isFile() || stat.size > 15 * 1024 * 1024) throw Error();
    // Keep an image out of a single multi-megabyte JSON string on the phone.
    // Yield between chunks so that an approval, Stop or a session change wins.
    const stream = fs.createReadStream(file, {highWaterMark: 128 * 1024});
    let offset = 0;
    for await (const bytes of stream) {
      if (socket !== source || current !== msg.sessionId) return;
      relay({type: 'image', sessionId: current, key: msg.key, offset,
        size: stat.size, data: bytes.toString('base64')});
      offset += bytes.length;
    }
    if (!offset || offset !== stat.size) throw Error();
  } catch { if (socket === source) relay({type: 'image', sessionId: msg.sessionId, key: msg.key}); }
}

function attachments(files) {
  if (!files?.length) return [];
  if (files.length > 8) throw Error();
  const dir = path.join(app, 'data/acp-attachments');
  fs.mkdirSync(dir, {recursive: true, mode: 0o700});
  let total = 0;
  return files.map(f => {
    const name = f.name.replace(/[\x00-\x1f/\\:]/g, '_').replace(/^\.+/, '').slice(-120) || 'file';
    const bytes = Buffer.from(f.data, 'base64');
    total += bytes.length;
    if (total > 8 * 1024 * 1024) throw Error();
    const target = path.join(fs.mkdtempSync(path.join(dir, 'mobile-')), name);
    fs.writeFileSync(target, bytes, {flag: 'wx', mode: 0o600});
    return target;
  });
}

const actions = {prompt: 'text promptId queue steer turnCount', queue: 'action promptId', cancel: '', seen: '', permission: 'requestId optionId cancelled',
  question: 'requestId action content', model: 'modelId', mode: 'modeId', config: 'configId value'};

async function receive(m) {
  if (m.type === 'bye') { detach(); process.exit(0); }
  if (m.type === 'ping') return relay({type: 'pong'});
  if (m.type === 'start') return start();
  if (!bridge || !agents) return;
  if (m.type === 'list') return directory();
  if (m.type === 'detach') return detach();
  if (m.type === 'open') return open(m);
  if (m.type === 'history' && agents.some(a => a.id === m.agent)) {
    const query = new URLSearchParams({cwd: folder(m.cwd)});
    const result = await api('agents/' + encodeURIComponent(m.agent) + '/sessions?' + query);
    return relay({type: 'history', key: m.key, sessions: result.sessions.slice(0, 200)
      .map(s => pick(s, 'id acpSessionId agentId title cwd updatedAt live'))});
  }
  if (!current || m.sessionId !== current || socket?.readyState !== WebSocket.OPEN) return;
  if (m.type === 'image') return image(m);
  if (!Object.hasOwn(actions, m.type)) return;
  const command = {...pick(m, actions[m.type]), sessionId: ownerId, commandId: m.commandId, type: m.type};
  if (m.type === 'prompt') {
    command.attachments = attachments(m.files);
    command.previewImages = true;
  }
  socket.send(JSON.stringify(command));
}

// Wait for the phone to finish attaching first. This also handles quick
// launches whose initial PTY output was consumed by a screen snapshot.
if (process.stdin.isTTY) {
  process.stdin.setRawMode(true);
  process.stdout.write('\x1b[?1049h');
}
const timer = setTimeout(() => process.exit(0), 65000);
let lastActivity = Date.now();
process.stdin.on('data', () => {
  timer.refresh();
  // Large uploads can span several heartbeat periods on a mobile connection.
  if (Date.now() - lastActivity > 12000) {
    lastActivity = Date.now();
    relay({type: 'pong'});
  }
});
const lines = require('node:readline').createInterface({input: process.stdin, crlfDelay: Infinity});
lines.on('close', () => { detach(); process.exit(0); });
lines.on('line', line => {
  if (line.length > 12582912) return;
  let m;
  try { m = JSON.parse(line); } catch { return; }
  timer.refresh();
  receive(m).catch(() => {
    if (m.type === 'history') relay({type: 'history', key: m.key, error: 'Could not load agent history.'});
    else if (m.type === 'open' || m.commandId) relay({type: 'error', sessionId: m.sessionId,
      commandId: m.commandId, error: m.type === 'open' ? 'Cannot open this folder or agent.' : 'Could not send this request.'});
    else fail('Cannot reach Herdr ACP. Check the installation and Node on this machine.');
  });
});
