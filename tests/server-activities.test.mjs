import assert from 'node:assert/strict';
import { test } from 'node:test';
import { spawn } from 'node:child_process';
import { mkdtemp, mkdir, writeFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { randomBytes } from 'node:crypto';
import { setTimeout as delay } from 'node:timers/promises';

async function retry(fn) {
  for (let count = 0; count < 100; count++) {
    const value = await fn();
    if (value) return value;
    await delay(30);
  }
  throw Error('O serviço não respondeu dentro do prazo.');
}

async function setup(t, fixture = true) {
  const dir = await mkdtemp(path.join(fixture ? tmpdir() : process.cwd(), 'codex-activities-'));
  const workspace = path.join(dir, 'project');
  const home = path.join(dir, '.codex');
  const skill = path.join(home, 'skills', 'local-test', 'SKILL.md');
  await mkdir(path.dirname(skill), { recursive: true });
  await writeFile(skill, '---\nname: local-test\ndescription: Test local skills discovery\n---\nExample\n');
  const port = 33000 + Math.floor(Math.random() * 22000);
  const token = randomBytes(32).toString('hex');
  if (fixture) await writeFile(path.join(dir, 'codex'), fixtureCodex, { mode: 0o755 });
  const service = spawn(process.execPath, ['server.mjs'], {
    env: {
      PATH: (fixture ? dir : process.env.CODEX_TEST_BIN_DIR) + ':' + process.env.PATH,
      HOME: dir, CODEX_HOME: home, CODEX_MOBILE_WORKSPACE: workspace, CODEX_MOBILE_TOKEN: token,
      CODEX_MOBILE_EMBEDDED: '1', CODEX_MOBILE_PORT: String(port)
    },
    stdio: ['ignore', 'ignore', 'inherit'], detached: true
  });
  t.after(async () => {
    try { process.kill(-service.pid); } catch {}
    await rm(dir, { recursive: true, force: true });
  });
  async function api(route, body) {
    const request = body ? { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) } : {};
    const response = await fetch('http://127.0.0.1:' + port + '/' + token + '/api/' + route, request);
    const data = await response.json();
    if (!response.ok) throw Error(data.error);
    return data;
  }
  await retry(() => api('health').catch(() => false));
  const chat = await api('new', {});
  return { api, chat, skill };
}

test('Codex CLI real em HOME isolado · catálogo MCP, leitura e gravação de skill', {
  skip: !process.env.CODEX_TEST_BIN_DIR
}, async t => {
  const { api, chat, skill } = await setup(t, false);
  const list = () => api('integrations?chat=' + chat.id);
  const inventory = await list();
  assert.deepEqual(inventory.errors, []);
  assert.ok(inventory.skills.some(entry => entry.path === skill && entry.enabled));
  await api('skill', { path: skill, enabled: false });
  assert.ok((await list()).skills.some(entry => entry.path === skill && !entry.enabled));
  await assert.rejects(api('skill', { chat: chat.id, path: '/unlisted', enabled: true }), /indisponível/);
});

test('Eventos incrementais, recuperação do turno, compactação, diffs e streaming', async t => {
  const { api, chat } = await setup(t);
  const state = () => api('state?chat=' + chat.id);
  const start = performance.now();
  await api('send', { chat: chat.id, text: 'events' });
  const snapshot = await retry(async () => { const s = await state(); return !s.chat.running && s; });
  t.diagnostic('20.000 deltas, incluindo inicialização do processo de teste e GET do estado final: ' + Math.round(performance.now() - start) + ' ms');
  const message = id => snapshot.chat.messages.find(m => m.id === id);
  assert.equal(snapshot.chats[0].cwd, chat.cwd);
  assert.equal(snapshot.chat.compactions, 1);
  assert.equal(message('patch').changes.length, 30);
  assert.equal(message('patch').added, 30);
  assert.equal(message('patch').status, 'completed');
  assert.equal(message('patch').changes.at(-1).path, '29.js');
  assert.equal(message('search').environment, 'Web');
  assert.equal(message('mcp').environment, 'MCP · docs');
  assert.equal(message('mcp').output, 'Resultado');
  assert.doesNotMatch(JSON.stringify(snapshot), /DO_NOT_SAVE/);
  assert.equal(message('agent').output, 'worker · completed · pronto');
  assert.equal(message('plan-turn').text, '1/1 etapas');
  assert.equal(message('final').text, 'x'.repeat(20000));
  assert.equal(message('missed').changes[0].removed, 1);
  assert.equal((await api('state?chat=' + chat.id + '&since=' + snapshot.version)).unchanged, true);
  await api('compact', { chat: chat.id });
  const next = await retry(async () => {
    const s = await api('state?chat=' + chat.id + '&since=' + snapshot.version);
    return s.chat?.compactions === 2 && s;
  });
  assert.ok(next.messagesDelta);
  assert.ok(next.chat.messages.every(m => m.type === 'compaction'));
});

test('Scripts sem patch em projeto pequeno geram diff, sem indexar .env ou anexos', async t => {
  const { api, chat } = await setup(t);
  await writeFile(path.join(chat.cwd, 'main.js'), 'before\nsecond\n');
  await writeFile(path.join(chat.cwd, 'old.py'), 'print(1)\n');
  await api('send', { chat: chat.id, text: 'shell' });
  const final = await retry(async () => { const s = await api('state?chat=' + chat.id); return !s.chat.running && s; });
  const changes = final.chat.messages.find(m => m.type === 'change')?.changes;
  assert.equal(changes.length, 3);
  assert.equal(changes.find(c => c.path === 'old.py').removed, 1);
  assert.equal(changes.find(c => c.path === 'new.ts').added, 1);
  assert.match(changes.find(c => c.path === 'main.js').diff, /-before\n\+after/);
  assert.doesNotMatch(JSON.stringify(final), /DO_NOT_SAVE/);
});

const fixtureCodex = `#!/usr/bin/env node
const fs = require('fs');
const send = value => process.stdout.write(JSON.stringify(value) + '\\n');
const emit = (method, data) => send({method, params: {threadId:'thread', turnId:'turn', ...data}});
const complete = item => emit('item/completed', {item});
require('readline').createInterface({input:process.stdin}).on('line', line => {
  const {id, method, params} = JSON.parse(line);
  if (!id) return;
  send({id,result: {thread:{id:'thread'}, turn:{id:'turn'}}});
  if (method === 'thread/compact/start') return emit('thread/compacted', {turnId:'new-turn'});
  if (method !== 'turn/start') return;
  emit('turn/started', {turn:{id:'turn'}});
  const items = [];
  if (params.input[0].text === 'shell') {
    const cwd = params.cwd;
    fs.writeFileSync(cwd + '/main.js', 'after\\nsecond\\n');
    fs.writeFileSync(cwd + '/new.ts', 'type X = string;\\n');
    fs.unlinkSync(cwd + '/old.py');
    fs.writeFileSync(cwd + '/.env', 'DO_NOT_SAVE');
    fs.mkdirSync(cwd + '/Anexos');
    fs.writeFileSync(cwd + '/Anexos/new.ts', 'DO_NOT_SAVE');
    complete({type:'commandExecution',id:'cmd',command:'build',status:'completed'});
  } else {
    complete({id:'compact',type:'contextCompaction'});
    emit('thread/compacted', {});
    emit('item/started', {item:{type:'fileChange', id:'patch', changes:[], status:'inProgress'}});
    emit('item/fileChange/patchUpdated',{itemId:'patch',changes:Array.from({length:30}, (_,i)=>({path:i+'.js',kind:{type:'add'},diff:'ok\\n'}))});
    complete({type:'fileChange',id:'patch',status:'completed',changes:[]});
    complete({type:'webSearch',id:'search', query:'buscar'});
    const mcp = {type:'mcpToolCall', id:'mcp',server:'docs',tool:'read',arguments:{private:'DO_NOT_SAVE'}};
    emit('item/started', {item:{...mcp,status:'inProgress'}});
    emit('item/mcpToolCall/progress', {itemId:'mcp', message:'Lendo'});
    complete({...mcp,status:'completed',result:{content:[{type:'text',text:'Resultado'},{type:'image',data:'DO_NOT_SAVE'}]}});
    complete({type:'collabAgentToolCall',id:'agent',tool:'wait',receiverThreadIds:['worker'],agentsStates:{worker:{status:'completed',message:'pronto'}}});
    emit('turn/plan/updated', {plan:[{status:'completed',step:'A'}]});
    for(let i=0;i<20000;i++) emit('item/agentMessage/delta',{itemId:'final',delta:'x'});
    items.push({type:'fileChange',id:'missed',status:'completed',changes:[{path:'file.c',kind:{type:'delete'},diff:'old'}]});
  }
  emit('turn/completed',{turn:{id:'turn',status:'completed',items}});
});
`;
