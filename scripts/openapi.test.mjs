import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { createServer } from 'node:http';
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';
import { promisify } from 'node:util';

const script = fileURLToPath(new URL('./openapi.mjs', import.meta.url));
const execFileAsync = promisify(execFile);

async function withApi(run) {
  const requests = [];
  const server = createServer((request, response) => {
    requests.push({ path: request.url, authorization: request.headers.authorization });
    response.setHeader('content-type', 'application/json');
    if (request.headers.authorization !== 'Bearer test-token') {
      response.statusCode = 401;
      response.end(JSON.stringify({ error: 'unauthorized' }));
      return;
    }
    response.end(JSON.stringify({ openapi: '3.1.0', info: { title: 'CampusFlow', version: '1' }, paths: {} }));
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const directory = await mkdtemp(join(tmpdir(), 'campusflow-openapi-'));
  try {
    await run({ baseUrl: `http://127.0.0.1:${server.address().port}`, output: join(directory, 'openapi.json'), requests });
  } finally {
    await new Promise(resolve => server.close(resolve));
    await rm(directory, { recursive: true, force: true });
  }
}

async function withTwoApis(run) {
  const requests = [[], []];
  const servers = requests.map(requestLog =>
    createServer((request, response) => {
      requestLog.push({ path: request.url, authorization: request.headers.authorization });
      response.setHeader('content-type', 'application/json');
      if (request.headers.authorization !== 'Bearer test-token') {
        response.statusCode = 401;
        response.end(JSON.stringify({ error: 'unauthorized' }));
        return;
      }
      response.end(
        JSON.stringify({
          openapi: '3.1.0',
          info: { title: 'CampusFlow', version: '1' },
          paths: {},
          servers: [
            { description: 'Generated server url', url: `http://${request.headers.host}/v1?view=public#docs` },
            { description: 'Custom local server', url: 'http://localhost:8080/custom' },
            { description: 'External API', url: 'https://api.example.test/v2?view=public' },
          ],
        }),
      );
    }),
  );

  await Promise.all(servers.map(server => new Promise(resolve => server.listen(0, '127.0.0.1', resolve))));
  const baseUrls = servers.map(server => `http://127.0.0.1:${server.address().port}`);
  const directory = await mkdtemp(join(tmpdir(), 'campusflow-openapi-origins-'));
  try {
    await run({ baseUrls, output: join(directory, 'openapi.json'), requests });
  } finally {
    await Promise.all(servers.map(server => new Promise(resolve => server.close(resolve))));
    await rm(directory, { recursive: true, force: true });
  }
}

function invoke(mode, baseUrl, output, token = 'test-token') {
  return execFileAsync(process.execPath, [script, mode], {
    encoding: 'utf8',
    env: {
      ...process.env,
      CAMPUSFLOW_API_BASE_URL: baseUrl,
      CAMPUSFLOW_API_OUTPUT: output,
      CAMPUSFLOW_API_TOKEN: token,
    },
  });
}

test('generate saves the protected OpenAPI document', async () => {
  await withApi(async ({ baseUrl, output, requests }) => {
    await invoke('generate', baseUrl, output);
    assert.equal(JSON.parse(await readFile(output, 'utf8')).info.title, 'CampusFlow');
    assert.deepEqual(requests, [{ path: '/v3/api-docs', authorization: 'Bearer test-token' }]);
  });
});

test('check fails when the saved contract differs from the live API', async () => {
  await withApi(async ({ baseUrl, output }) => {
    await writeFile(output, JSON.stringify({ openapi: '3.1.0', info: { title: 'Old', version: '1' }, paths: {} }));
    await assert.rejects(invoke('check', baseUrl, output), /does not match/);
  });
});

test('check accepts a matching generated contract', async () => {
  await withApi(async ({ baseUrl, output }) => {
    await invoke('generate', baseUrl, output);
    await invoke('check', baseUrl, output);
  });
});

test('check ignores a changed local generated origin and preserves external servers', async () => {
  await withTwoApis(async ({ baseUrls, output, requests }) => {
    await invoke('generate', baseUrls[0], output);
    const saved = JSON.parse(await readFile(output, 'utf8'));
    assert.equal(saved.servers[0].url, '/v1?view=public#docs');
    assert.deepEqual(saved.servers[1], { description: 'Custom local server', url: 'http://localhost:8080/custom' });
    assert.deepEqual(saved.servers[2], { description: 'External API', url: 'https://api.example.test/v2?view=public' });

    await invoke('check', baseUrls[1], output);
    assert.notEqual(new URL(baseUrls[0]).port, new URL(baseUrls[1]).port);
    assert.deepEqual(
      requests.map(log => log.map(request => request.path)),
      [['/v3/api-docs'], ['/v3/api-docs']],
    );
  });
});
