import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import { spawn, execFileSync } from 'node:child_process';
import readline from 'node:readline';

const archive = path.resolve('build/runtime/assets/context-mode.tgz');
const run = fs.existsSync(archive) && process.env.CODEX_CONTEXT_SMOKE === '1';

test('Context Mode setup, index, persistent search, hooks, resume and uninstall', { skip: !run, timeout: 180000 }, async t => {
  const cwd = fs.mkdtempSync(path.join(os.tmpdir(), 'mobile-cm-'));
  t.after(() => fs.rmSync(cwd, { recursive: true, force: true }));
  const env = { PATH: process.env.PATH, HOME: cwd, LANG: 'C.UTF-8', USER: 'root' };
  execFileSync('tar', ['-xzf', archive], { cwd, env });
  const cli = path.join(cwd, 'package/cli.mjs');
  const setup = (...flags) => execFileSync(process.execPath, [cli, 'setup', '--agents', 'codex', '--yes', '--quiet', ...flags], {
    cwd, env: { ...env, CONTEXT_MODE_DATA_DIR: path.join(cwd, '.local/state/codex-mobile/context-mode-setup') }, timeout: 120000
  });
  const config = path.join(cwd, '.codex/config.toml');
  fs.mkdirSync(path.dirname(config));
  fs.writeFileSync(config, 'model = "existing"\n');
  setup();
  assert.match(fs.readFileSync(config, 'utf8'), /mcp_servers.context-mode/);
  const hooks = JSON.parse(fs.readFileSync(path.join(cwd, '.codex/hooks.json'))).hooks;
  for (const name of ['SessionStart', 'UserPromptSubmit', 'PreToolUse', 'PostToolUse']) assert.ok(hooks[name]?.length);
  const session = 'mobile-test';
  const hook = (hook_event_name, data) => execFileSync(process.execPath, ['package/hook.mjs', '--agent', 'codex'], {
    cwd, env, input: JSON.stringify({ cwd, session_id: session, hook_event_name, ...data })
  });
  hook('SessionStart', { source: 'startup' });
  hook('UserPromptSubmit', { prompt: 'Testar compactação e retomar o projeto Brasilia' });
  async function connect(codex = false) {
    const p = spawn(codex ? 'codex' : process.execPath, codex ? ['app-server'] : ['package/server.mjs', '--agent', 'codex'], { cwd, env, stdio: ['pipe','pipe','inherit'] });
    t.after(() => p.kill());
    const lines = readline.createInterface({input:p.stdout})[Symbol.asyncIterator]();
    let id = 0;
    function send(method, params, requestId) {
      p.stdin.write(JSON.stringify({jsonrpc:'2.0', id: requestId, method, params})+'\n');
    }
    async function request(method, params) {
      send(method, params, ++id);
      for (;;) {
        const line = await lines.next();
        assert.ok(!line.done);
        const r = JSON.parse(line.value);
        if (r.id !== id) continue;
        assert.ok(!r.error, JSON.stringify(r.error));
        assert.ok(!r.result.isError, JSON.stringify(r.result.content));
        return r.result;
      }
    }
    if (codex) {
      await request('initialize', { clientInfo:{ name:'mobile-test', version:'1' }, capabilities:{ experimentalApi:true } });
      send('initialized', {});
      const hookList = (await request('hooks/list', {cwds:[cwd]})).data[0].hooks;
      assert.equal(hookList.filter(h => h.trustStatus === 'trusted' && h.enabled).length, 4);
      const server = (await request('mcpServerStatus/list', {serverName:'context-mode'})).data[0];
      assert.ok(server.tools.ctx_search && server.tools.ctx_resume);
      const started = await request('thread/start', {cwd,ephemeral:true});
      const report = await request('mcpServer/tool/call', {threadId:started.thread.id,server:'context-mode',tool:'ctx_stats',arguments:{}});
      assert.ok(report.content.some(item => item.type === 'text' && item.text));
      p.stdin.end();
      return;
    }
    await request('initialize', { protocolVersion:'2025-06-18', clientInfo:{ name:'mobile-test', version:'1' }, capabilities:{} });
    send('notifications/initialized', {});
    const tools = (await request('tools/list', {})).tools.map(x => x.name);
    assert.ok(['ctx_index','ctx_search','ctx_resume','ctx_stats','ctx_execute'].every(name => tools.includes(name)));
    return {
      call: async (name, args) => (await request('tools/call', {name, arguments:args})).content[0].text,
      close: () => p.stdin.end()
    };
  }
  await connect(true);
  const first = await connect();
  const file = 'output.log';
  const body = 'log line repeated for size\n'.repeat(5000) + '\nprojectmarker CORRECTRESULT\n';
  fs.writeFileSync(path.join(cwd, file), body);
  const start = performance.now();
  const result = await first.call('ctx_index', { path: path.join(cwd, file) });
  t.diagnostic('index ' + Buffer.byteLength(body) + ' bytes in ' + (performance.now() - start).toFixed(1) + ' ms, reply ' + Buffer.byteLength(result) + ' bytes');
  first.close();
  const second = await connect();
  const before = performance.now();
  const hit = await second.call('ctx_search', {queries:['projectmarker']});
  assert.match(hit, /CORRECTRESULT/);
  t.diagnostic('search after restart ' + (performance.now() - before).toFixed(1) + ' ms, reply ' + Buffer.byteLength(hit) + ' bytes');
  const resume = await second.call('ctx_resume', { session });
  assert.match(resume, /Brasilia/);
  const stats = await second.call('ctx_stats', {});
  assert.ok(stats.length > 0);
  second.close();
  setup('--remove');
  assert.equal(fs.readFileSync(config,'utf8'), 'model = "existing"\n');
});
