import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { PassThrough } from 'node:stream';
import { runInNewContext } from 'node:vm';

const source = readFileSync(new URL('../../main/assets/acp-client.cjs', import.meta.url), 'utf8');
const placeChat = runInNewContext(source + '\nplaceChat', {
  require: createRequire(import.meta.url), process: { env: {}, stdin: new PassThrough() }, setTimeout() {},
});
const mobile = { id: 'phone', agentId: 'codex', agentName: 'Codex', cwd: '/app', acpSessionId: 'thread' };

test('only an older bridge rejecting an absolute image link tries the temporary preview helper', async () => {
  const uri = '/private/tmp/review/02-missing-field.png';
  const args = [];
  const realRequire = createRequire(import.meta.url);
  const bridge = {port: 1234};
  let status = 400;
  const request = runInNewContext(source + '\nbridge = info; current = "phone"; linkedImage', {
    process: { env: {}, stdin: new PassThrough() }, setTimeout() {}, AbortSignal, info: bridge,
    require: name => name !== 'node:child_process' ? realRequire(name) : {
      execFile(file, values, options, done) {
        assert.ok(file.endsWith('/herdr-acp-bridge'));
        args.push([...values]);
        done(null, {stdout: JSON.stringify({preview: {asset: 'temporary'}})});
      },
    },
    fetch: async (url, options) => {
      assert.equal(url, 'http://127.0.0.1:1234/api/sessions/phone/preview');
      assert.equal(options.method, 'POST');
      return {ok: status === 200, status, json: () => ({preview: {asset: 'normal'}})};
    },
  });
  assert.equal((await request(uri)).preview.asset, 'temporary');
  await assert.rejects(request('relative.png'));
  await assert.rejects(request('https://example.org/image.png'));
  status = 404;
  await assert.rejects(request(uri));
  bridge.temporaryImagePreviews = true;
  status = 400;
  await assert.rejects(request(uri));
  status = 200;
  assert.equal((await request(uri)).preview.asset, 'normal');
  assert.deepEqual(args, [['preview-temp', uri]]);
});

test('app spaces are created once per host, and repeated connections never duplicate a tab', async () => {
  let doc = { value: null, version: 0 };
  const call = async (method, params) => {
    assert.equal(params.name, 'herdr-app');
    if (method === 'doc.get') return structuredClone(doc);
    assert.equal(method, 'doc.set');
    assert.equal(params.version, doc.version);
    doc = { value: structuredClone(params.value), version: doc.version + 1 };
  };
  await placeChat('Flock', mobile, call);
  await placeChat('Flock', mobile, call);
  await placeChat('Flock', { ...mobile, id: 'second' }, call);
  await placeChat('Chompy', { ...mobile, id: 'third' }, call);
  assert.equal(doc.version, 3);
  assert.deepEqual(doc.value.spaces.map(s => [s.name, s.tabs.length]), [['Flock', 2], ['Chompy', 1]]);
  const [first, second] = doc.value.spaces[0].tabs;
  assert.notEqual(first.id, second.id);
  assert.deepEqual(first.root.children[0].content, { mod: 'acp-chat', props: {
    mode: 'chat', agent: 'codex', cwd: '/app', sessionId: 'phone', resumeAcpId: 'thread', mobile: true,
  } });
});

test('a concurrent desktop edit survives and the winning app space is reused', async () => {
  const personal = { id: 'personal', name: 'Work', tabs: [{ id: 'keep' }] };
  const concurrent = { id: 'existing', name: 'Flock', tabs: [{ id: 'shell' }], future: true };
  let version = 3;
  let saved;
  await placeChat('Flock', mobile, async (method, params) => {
    if (method === 'doc.get') return { version, value: {
      selected: 'personal', spaces: structuredClone(version === 3 ? [personal] : [personal, concurrent]),
    } };
    assert.equal(params.version, version);
    if (version++ === 3) throw { data: { kind: 'conflict' } };
    saved = params.value;
  });
  assert.equal(saved.selected, 'personal');
  assert.equal(saved.spaces.length, 2);
  assert.deepEqual(saved.spaces[0], personal);
  assert.equal(saved.spaces[1].id, 'existing');
  assert.equal(saved.spaces[1].future, true);
  assert.equal(saved.spaces[1].tabs.length, 2);
  assert.equal(saved.spaces[1].tabs[0].id, 'shell');
});

test('skip missing app names and never overwrite an unsupported layout', async () => {
  await placeChat(undefined, mobile, () => assert.fail());
  await assert.rejects(placeChat('Flock', mobile, async method => {
    assert.equal(method, 'doc.get');
    return { value: { other: true }, version: 11 };
  }), /Unsupported layout/);
});

const testClient = () => {
  const events = [], sockets = [];
  class Socket {
    static OPEN = 1;
    readyState = 1;
    sent = [];
    constructor(url) { this.query = new URL(url).searchParams; sockets.push(this); }
    send(data) { this.sent.push(JSON.parse(data)); }
    close() { this.readyState = 3; }
    emit(data) { this.onmessage({data:JSON.stringify(data)}); }
  }
  const api = runInNewContext(source + `
    bridge = {token:'fixture', port:1234};
    settings = () => ({enabled:true, agents:{}, preferredModels:{}});
    agents = [{id:'sample'}];
    ({remotePanes, receive, setPanes: rows => mirrors = new Map(rows.map(p => [p.id, p])),
      setRemote: rows => remoteSessions = rows, remotePreview});
  `, {
    require:createRequire(import.meta.url), process:{env:{},stdin:new PassThrough(),
      stdout:{write:line => events.push(JSON.parse(line.trim().slice(5)))}},
    setTimeout(fn,ms) { return globalThis.setTimeout(fn,ms).unref(); }, clearTimeout,
    WebSocket:Socket, URLSearchParams, Buffer,
  });
  return {events, sockets, ...api};
};

test('remote discovery uses only directly connected layouts and skips nested and disabled chats', async () => {
  const client = testClient();
  const host = {state:'connected',target:'studio'};
  const tab = (id, props) => ({name:'Work',root:{children:[{id,content:{mod:'acp-chat',props}}]}});
  const read = async (method, params) => {
    if (method === 'machine.list') return {machines:[
      {...host,name:'studio'}, {...host,name:'backup'}, {...host,name:'nested',via:'studio'},
      {...host,name:'temp',temporary:true}, {...host,name:'offline',state:'disconnected'},
      {...host,name:'busy'},
    ]};
    assert.equal(method, 'doc.get');
    assert.equal(params.name, 'herdr-app');
    if (params.on === 'busy') throw Error('unavailable');
    const tabs = [tab('p1',{mode:'chat',agent:'codex',cwd:'/work'}),
      tab('p2',{agent:'codex',sessionId:'mobile_123'}),tab('p3',{agent:'off'}),
      tab('x/p4',{agent:'codex'}),tab('p5',{agent:'codex',machine:'other'}),tab('p6',{agent:'codex',mode:'setup'})];
    return {value:{spaces:[{tabs}]}};
  };
  const rows = await client.remotePanes({agents:{off:false}},read);
  assert.deepEqual(Array.from(rows,r=>r.machine), ['studio','studio','backup','backup']);
  assert.equal(new Set(rows.map(r=>r.id)).size,4);
  assert.equal(rows[1].session,'mobile_123');
  assert.equal(rows[0].id,(await client.remotePanes({agents:{off:false}},read))[0].id);
  assert.equal(client.sockets.length,0);
});

test('mirrors translate both directions, fetch previews from the owner and refuse a replacement session', async () => {
  const {events,sockets,setPanes,receive,remotePreview} = testClient();
  const row = {machine:'studio',id:'mirror_id',pane:'p1',agentId:'codex'};
  setPanes([row]);
  const open = {type:'open',machine:row.machine,sessionId:row.id,agent:row.agentId};
  const hello = {type:'hello',session:{id:'real',agentId:'codex',revision:4,items:[]},commandAcks:true};
  await receive(open);
  const ws = sockets[0];
  assert.equal(ws.query.get('mirror'),'studio');
  assert.equal(ws.query.get('pane'),'p1');
  assert.ok(!ws.query.has('session') && !ws.query.has('create'));
  ws.emit(hello);
  assert.equal(events.at(-1).session.id,row.id);
  assert.equal(events.at(-1).session.ownerSessionId,'real');
  assert.equal(events.at(-1).session.machine,row.machine);
  ws.emit({type:'session.delta',sessionId:'foreign',delta:{revision:5}});
  assert.equal(events.length,1);
  ws.emit({type:'session.delta',sessionId:'real',delta:{id:'real',revision:5}});
  assert.equal(events.at(-1).delta.id,row.id);
  assert.equal(events.at(-1).sessionId,row.id);
  await receive({type:'prompt',text:'Hi',steer:true,queue:true,promptId:'id',sessionId:row.id,commandId:'c'});
  assert.equal(ws.sent[0].sessionId,'real');
  assert.equal(ws.sent[0].steer,true);
  ws.emit({type:'ack',commandId:'c',sessionId:'real'});
  assert.equal(events.at(-1).sessionId,row.id);
  const ready = remotePreview({uri:'/tmp/image.png'});
  const request = ws.sent.at(-1);
  assert.equal(request.type,'preview');
  assert.equal(request.sessionId,'real');
  ws.emit({type:'ack',commandId:request.commandId,preview:{asset:'file'}});
  assert.equal(await ready,'file');
  assert.equal(events.at(-1).commandId,'c');
  await receive({...open,ownerSessionId:'old'});
  sockets.at(-1).emit(hello);
  assert.equal(events.at(-1).type,'gone');
  for (const change of [{create:true},{machine:'unlisted'},{sessionId:'mirror_missing'}]) {
    await receive({...open,...change});
    assert.equal(events.at(-1).type,'gone');
  }
  assert.equal(sockets.length,2);
});

test('remote history resumes only an agent, host and folder present in the directory', async () => {
  const {events,sockets,setRemote,receive} = testClient();
  const row = {machine:'studio',id:'old',agentId:'codex',cwd:'/remote-only',acpSessionId:'thread'};
  const open = {type:'open',agent:'codex',machine:'studio',sessionId:'mobile_next',create:true,
    cwd:row.cwd,resumeAcpId:'thread'};
  setRemote([row]);
  for (const change of [{machine:'other'},{cwd:'/other'},{resumeAcpId:'unknown'}]) {
    await receive({...open,...change});
    assert.equal(events.at(-1).type,'gone');
  }
  assert.equal(sockets.length,0);
  await receive(open);
  sockets[0].onopen();
  assert.deepEqual(sockets[0].sent[0].params,
    {machine:'studio',agent:'codex',cwd:'/remote-only',resumeAcpId:'thread'});
  sockets[0].emit({type:'hello',session:{...row,id:'mobile_next'},commandAcks:true});
  assert.equal(events.at(-1).session.machine,'studio');
});
