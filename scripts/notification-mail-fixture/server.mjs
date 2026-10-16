import { createServer } from 'node:http';
import { createFakeGateway } from './src/gateway.mjs';
import { readJson } from './src/request-body.mjs';

const port = Number(process.env.MAIL_FIXTURE_PORT ?? '8787');
if (!Number.isInteger(port) || port < 1 || port > 65535) {
  throw new TypeError('MAIL_FIXTURE_PORT must be an integer from 1 to 65535');
}

let gateway = createFakeGateway();

function sendJson(response, status, body) {
  response.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store',
  });
  response.end(JSON.stringify(body));
}

const server = createServer(async (request, response) => {
  const url = new URL(request.url ?? '/', 'http://127.0.0.1');

  if (request.method === 'GET' && url.pathname === '/__fixture/status') {
    sendJson(response, 200, {
      status: 'ready',
      idempotencyWindowMs: gateway.idempotencyWindowMs(),
      outboundDelivery: false,
      persistence: 'memory-only',
    });
    return;
  }

  if (request.method === 'GET' && url.pathname === '/__fixture/inbox') {
    sendJson(response, 200, { messages: gateway.getInbox() });
    return;
  }

  if (request.method === 'POST' && url.pathname === '/__fixture/next-mode') {
    try {
      const body = await readJson(request);
      gateway.setNextMode(body.mode);
      sendJson(response, 200, { mode: body.mode, appliesTo: 'next new idempotency key' });
    } catch (error) {
      sendJson(response, 400, { code: 'INVALID_MODE', message: error.message });
    }
    return;
  }

  if (request.method === 'POST' && url.pathname === '/__fixture/reset') {
    gateway = createFakeGateway();
    sendJson(response, 200, { reset: true, inboxCount: 0 });
    return;
  }

  if (request.method === 'POST' && url.pathname === '/v1/emails') {
    try {
      const email = await readJson(request);
      const result = gateway.deliver(email, request.headers['idempotency-key']);
      if (result.outcome === 'UNKNOWN') {
        response.destroy();
        return;
      }
      sendJson(response, result.httpStatus, result);
    } catch (error) {
      const status = error instanceof RangeError ? 413 : 400;
      sendJson(response, status, { outcome: 'PERMANENT_FAILURE', httpStatus: status, code: 'INVALID_REQUEST', message: error.message });
    }
    return;
  }

  sendJson(response, 404, { code: 'NOT_FOUND' });
});

server.listen(port, '127.0.0.1', () => {
  process.stdout.write(`Fake mail fixture listening at http://127.0.0.1:${port}\n`);
});

server.on('error', error => {
  process.stderr.write(`${error.message}\n`);
  process.exitCode = 1;
});
