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
