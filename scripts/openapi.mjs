import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';

function normalize(value) {
  if (Array.isArray(value)) return value.map(normalize);
  if (value !== null && typeof value === 'object') {
    return Object.fromEntries(
      Object.keys(value)
        .sort()
        .map(key => [key, normalize(value[key])]),
    );
  }
  return value;
}

function documentText(document) {
  if (!document || !String(document.openapi).startsWith('3.') || typeof document.paths !== 'object' || document.paths === null) {
    throw new Error('the response is not an OpenAPI 3 document');
  }
  return `${JSON.stringify(normalize(document), null, 2)}\n`;
}

async function main() {
  const mode = process.argv[2];
  if (!['generate', 'check'].includes(mode)) throw new Error('expected generate or check');

  const token = process.env.CAMPUSFLOW_API_TOKEN;
  if (!token) throw new Error('set CAMPUSFLOW_API_TOKEN for an authorized account');

  const baseUrl = process.env.CAMPUSFLOW_API_BASE_URL ?? 'http://localhost:8080';
  const endpoint = new URL('/v3/api-docs', baseUrl);
  if (!['http:', 'https:'].includes(endpoint.protocol)) throw new Error('API URL must use HTTP or HTTPS');

  const response = await fetch(endpoint, { headers: { Authorization: `Bearer ${token}`, Accept: 'application/json' } });
  if (!response.ok) throw new Error(`GET /v3/api-docs returned HTTP ${response.status}`);

  const live = documentText(await response.json());
  const output = resolve(process.env.CAMPUSFLOW_API_OUTPUT ?? 'docs/api/openapi.json');

  if (mode === 'generate') {
    await mkdir(dirname(output), { recursive: true });
    await writeFile(output, live);
    console.log(`OpenAPI written to ${output}`);
    return;
  }

  const saved = documentText(JSON.parse(await readFile(output, 'utf8')));
  if (saved !== live) throw new Error(`${output} does not match the live API`);
  console.log(`OpenAPI matches ${output}`);
}

main().catch(error => {
  console.error(`OpenAPI: ${error.message}`);
  process.exitCode = 1;
});
