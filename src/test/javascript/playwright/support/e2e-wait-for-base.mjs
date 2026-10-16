const required = name => {
  const value = process.env[name]?.trim();
  if (!value) throw new Error(`e2e_wait_missing_${name.toLowerCase()}`);
  return value;
};

const base = new URL(required('E2E_BASE_URL'));
if (
  base.protocol !== 'http:' ||
  !['127.0.0.1', 'localhost', '[::1]', '::1'].includes(base.hostname) ||
  !base.port ||
  base.pathname !== '/' ||
  base.search ||
  base.hash
) {
  throw new Error('e2e_wait_requires_explicit_loopback_http_origin');
}

const deadline = Date.now() + 180_000;
while (Date.now() < deadline) {
  try {
    const response = await fetch(base, { signal: AbortSignal.timeout(1000) });
    if (response.ok) process.exit(0);
    if (response.status < 500) throw new Error('e2e_wait_unexpected_http_status');
  } catch (error) {
    if (error instanceof Error && error.message === 'e2e_wait_unexpected_http_status') throw error;
  }
  await new Promise(resolve => setTimeout(resolve, 250));
}

throw new Error('e2e_wait_owned_server_timeout');
