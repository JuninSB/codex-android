import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, writeFile, mkdir, readFile, rm, stat } from 'node:fs/promises';
import { spawn } from 'node:child_process';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';

async function waitFor(fn) {
  for (let i = 0; i < 100; i++) { const value = await fn(); if (value) return value; await delay(50); }
  throw new Error('tempo esgotado');
}

for (const mode of ["initial", "during", "saved"]) test(`Aprovações e eventos com YOLO (${mode})`, async () => {
  const dir = await mkdtemp(path.join(tmpdir(), 'codex-yolo-'));
  const workspace = path.join(dir, 'workspace');
  await mkdir(workspace);
  const mock = path.join(dir, 'codex');
  const responses = path.join(dir, 'responses');
  await writeFile(mock, `#!/usr/bin/env node
const fs = require('fs');
const readline = require('readline');
const emit = value => process.stdout.write(JSON.stringify(value)+'\\n');
readline.createInterface({ input: process.stdin }).on('line', line => {
  const m=JSON.parse(line);
  if (m.id && !m.method) { fs.appendFileSync(process.env.MOCK_RESPONSES,JSON.stringify(m)+'\\n'); return; }
  if (m.method==='initialize') emit({id:m.id,result:{}});
  else if (m.method==='model/list') emit({id:m.id,result:{data:m.params.includeHidden ? [{model:'gpt-6.3-astra',hidden:true}] : []}});
  else if (m.method==='thread/start') emit({id:m.id,result:{thread:{id:'thread-1'},model:'model'}});
  else if (m.method==='turn/start') {
    emit({id:m.id,result:{turn:{id:'turn-1'}}});
    emit({method:'turn/started',params:{threadId:'thread-1',turn:{id:'turn-1'}}});
    const event = (method, item) => emit({method,params:{threadId:'thread-1',item}});
    event('item/started', {id:'compact',type:'contextCompaction'});
    event('item/completed', {id:'compact',type:'contextCompaction'});
    event('item/completed', {id:'edit',type:'fileChange',status:'completed',changes:[
      {path:'hello.txt',diff:['--- a/hello.txt','+++ b/hello.txt','@@ -1 +1,2 @@','-old','+new','+++literal'].join(String.fromCharCode(10))},
      {path:'new.txt',kind:{type:'add'},diff:['first','second',''].join(String.fromCharCode(10))}
    ]});
    for (const [id,method,params] of [
      [701,'item/commandExecution/requestApproval',{command:'cat /tmp/test'}],
      [702,'item/fileChange/requestApproval',{}],
      [703,'item/permissions/requestApproval',{permissions:{file_system:{read:['/tmp']}}}],
      [704,'item/tool/call',{tool:'adb_shell',arguments:{command:'id'}}],
      [705,'item/tool/call',{tool:'termux_shell',arguments:{command:'pwd'}}],
      [706,'item/tool/call',{tool:'device_control',arguments:{action:'screenshot'}}],
      [707,'item/tool/requestUserInput',{questions:[]}],
      [708,'item/tool/call',{tool:'project_browser',arguments:{action:'screenshot'}}]
    ]) emit({id,method,params:{threadId:'thread-1',...params}});
  }
});
`, { mode: 0o755 });
  const port = 28000 + Math.floor(Math.random() * 20000);
  const token = 'a'.repeat(64);
  const child = spawn(process.execPath, ['server.mjs'], { cwd: process.cwd(), env: { ...process.env,
    PATH: dir + ':' + process.env.PATH, CODEX_MOBILE_EMBEDDED:'1', CODEX_MOBILE_TOKEN:token,
    CODEX_MOBILE_PORT:String(port), CODEX_MOBILE_STATE:path.join(dir,'state'),
    CODEX_MOBILE_WORKSPACE:workspace, CODEX_MOBILE_INTERNAL_WORKSPACE:workspace, MOCK_RESPONSES:responses
  }, stdio:'ignore' });
  const base = `http://127.0.0.1:${port}/${token}/api/`;
  const get = async route => { const r = await fetch(base + route); if (!r.ok) throw Error(await r.text()); return r.json(); };
  const post = async (route, body) => { const r = await fetch(base + route, {method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(body)}); if (!r.ok) throw Error(await r.text()); return r.json(); };
  try {
    await waitFor(() => get('health').catch(() => null));
    const {id} = await post('new', {});
    if (mode === 'saved') {
      const empty = await post('new', {});
      await post('conversation', {chat:empty.id,action:'delete'});
      await assert.rejects(stat(empty.cwd), {code:'ENOENT'});
      const populated = await post('new', {});
      await writeFile(path.join(populated.cwd, '.keep'), 'preservar');
      await post('conversation', {chat:populated.id,action:'delete'});
      assert.equal(await readFile(path.join(populated.cwd, '.keep'),'utf8'), 'preservar');
      const custom = path.join(workspace, 'custom');
      await mkdir(custom);
      const linked = await post('new', {cwd:custom});
      await post('conversation', {chat:linked.id,action:'delete'});
      assert.ok((await stat(custom)).isDirectory());
      await post('yolo', {enabled:true});
    }
    assert.equal((await get('models'))[0].model, 'gpt-6.3-astra');
    await post('send', {chat:id,text:'testar',yolo:mode === 'initial'});
    if (mode === 'during') {
      await waitFor(async () => { const s=await get('state?chat='+id); return s.approvals?.length===8 && s; });
      await post('yolo', {enabled:true});
    }
    const state = await waitFor(async () => { const s=await get('state?chat='+id); return s.automatic?.length===2 && s.approvals?.length===3 && s; });
    assert.deepEqual(state.automatic.map(x => x.params.target).sort(), ['ADB shell','Termux']);
    assert.equal(state.chat.messages.find(x => x.id === 'compact').status, 'completed');
    const [edit, created] = state.chat.messages.find(x => x.id === 'edit').changes;
    assert.deepEqual([edit.added, edit.removed], [2, 1]);
    assert.deepEqual([created.added, created.removed], [2, 0]);
    assert.ok(state.approvals.some(x => x.params.target === 'Controle do dispositivo'));
    assert.ok(state.approvals.some(x => x.method === 'item/tool/requestUserInput'));
    const preview = state.approvals.find(x => x.params.target === 'Prévia local');
    assert.ok(preview);
    const waiting = await get('state?chat='+id+'&since='+state.version);
    assert.ok(waiting.unchanged);
    assert.deepEqual(waiting.approvals.map(a => a.id), [preview.id]);
    const key = {chat:id,id:preview.id};
    await assert.rejects(post('android/start', {...key, automatic:true}));
    await post('android/start', key);
    const image = 'data:image/jpeg;base64,QUJDRA==';
    await post('android/result', {...key,exit:0,stdout:'400 × 800',image});
    const delta = await get('state?chat='+id+'&since='+state.version+'&catalog='+state.catalogVersion);
    assert.equal(delta.chats, undefined);
    assert.ok(delta.chat.messages.some(m => m.environment === 'Prévia local' && m.status === 'completed'));
    assert.ok(!JSON.stringify(delta).includes('QUJDRA=='));
    const answered = await waitFor(async () => { const text=await readFile(responses,'utf8').catch(()=>''); const a=text.trim().split('\n').filter(Boolean).map(JSON.parse); return a.length>=4 && a; });
    assert.deepEqual(answered.find(x=>x.id===708).result.contentItems.at(-1),{type:'inputImage',imageUrl:image});
    assert.equal(answered.find(x=>x.id===701)?.result.decision, 'accept');
    assert.equal(answered.find(x=>x.id===702)?.result.decision, 'accept');
    assert.deepEqual(answered.find(x=>x.id===703)?.result.permissions, {file_system:{read:['/tmp']}});
  } finally { child.kill(); await rm(dir,{recursive:true,force:true}); }
});
