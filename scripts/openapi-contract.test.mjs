import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { copyFile, mkdir, mkdtemp, readFile, rm, symlink, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';
import { promisify } from 'node:util';
import SwaggerParser from '@apidevtools/swagger-parser';

const script = fileURLToPath(new URL('./openapi-contract.mjs', import.meta.url));
const projectRoot = fileURLToPath(new URL('../', import.meta.url));
const run = promisify(execFile);

const validContract = `openapi: 3.0.3
info:
  title: Contract test
  version: 1.0.0
paths:
  /api/example:
    get:
      operationId: getExample
      responses:
        '200':
          description: Example
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/Example'
components:
  schemas:
    Example:
      type: object
      additionalProperties: false
      required: [id]
      properties:
        id:
          type: integer
          format: int64
`;

async function inTempDirectory(callback) {
  const directory = await mkdtemp(join(tmpdir(), 'campusflow-contract-'));
  try {
    const input = join(directory, 'contract.yaml');
    const output = join(directory, 'contract.ts');
    await writeFile(input, validContract);
    await callback({ input, output });
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
}

function invoke(mode, input, output) {
  return run(process.execPath, [script, mode, input, output], { encoding: 'utf8' });
}

test('generates deterministic TypeScript from a valid local OpenAPI document', async () => {
  await inTempDirectory(async ({ input, output }) => {
    await invoke('generate', input, output);
    const first = await readFile(output, 'utf8');
    assert.match(first, /GetExampleData/);
    assert.match(first, /export type Example/);
    await invoke('generate', input, output);
    assert.equal(await readFile(output, 'utf8'), first);
    await invoke('check', input, output);
  });
});

test('default generate restores a missing canonical output in an isolated project', async () => {
  const directory = await mkdtemp(join(tmpdir(), 'campusflow-canonical-project-'));
  try {
    const isolatedScript = join(directory, 'scripts/openapi-contract.mjs');
    const isolatedContract = join(directory, 'docs/api/campusflow.openapi.yaml');
    const output = join(directory, 'src/main/webapp/app/shared/api/campusflow.ts');
    await mkdir(join(directory, 'scripts'), { recursive: true });
    await mkdir(join(directory, 'docs/api'), { recursive: true });
    await mkdir(join(directory, 'src/main/webapp/app/shared/api'), { recursive: true });
    await copyFile(script, isolatedScript);
    await copyFile(join(projectRoot, 'docs/api/campusflow.openapi.yaml'), isolatedContract);
    for (const name of ['eslint.config.ts', 'tsconfig.json', 'tsconfig.typecheck.json', 'tsconfig.vitest.json']) {
      await copyFile(join(projectRoot, name), join(directory, name));
    }
    await writeFile(join(directory, 'package.json'), '{"type":"module"}\n');
    await symlink(join(projectRoot, 'node_modules'), join(directory, 'node_modules'), 'dir');
    await assert.rejects(readFile(output), { code: 'ENOENT' });

    const invokeDefault = mode => run(process.execPath, [isolatedScript, mode], { cwd: directory, encoding: 'utf8' });
    await invokeDefault('generate');
    const first = await readFile(output);
    assert.match(first.toString('utf8'), /export type TeamCardDTO =/);
    await invokeDefault('generate');
    assert.deepEqual(await readFile(output), first);
    await invokeDefault('check');
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
});

test('check rejects stale generated types', async () => {
  await inTempDirectory(async ({ input, output }) => {
    await invoke('generate', input, output);
    await writeFile(output, 'export type Outdated = never;\n');
    await assert.rejects(invoke('check', input, output), error => {
      assert.match(`${error.stdout}${error.stderr}`, /generated types are out of date/);
      return true;
    });
  });
});

test('generation rejects a broken local reference without writing output', async () => {
  await inTempDirectory(async ({ input, output }) => {
    await writeFile(input, validContract.replace('#/components/schemas/Example', '#/components/schemas/Missing'));
    await assert.rejects(invoke('generate', input, output), error => {
      assert.match(`${error.stdout}${error.stderr}`, /Missing|reference|ref/i);
      return true;
    });
    await assert.rejects(readFile(output, 'utf8'), { code: 'ENOENT' });
  });
});

test('generation rejects external file references so the canonical contract is self-contained', async () => {
  await inTempDirectory(async ({ input, output }) => {
    await writeFile(join(input, '..', 'external.yaml'), 'type: object\nproperties:\n  id:\n    type: integer\n');
    await writeFile(input, validContract.replace('#/components/schemas/Example', './external.yaml'));
    await assert.rejects(invoke('generate', input, output));
    await assert.rejects(readFile(output, 'utf8'), { code: 'ENOENT' });
  });
});

test('the canonical contract and checked types preserve the approved safety boundaries', async () => {
  const input = fileURLToPath(new URL('../docs/api/campusflow.openapi.yaml', import.meta.url));
  const output = fileURLToPath(new URL('../src/main/webapp/app/shared/api/campusflow.ts', import.meta.url));
  const contract = await SwaggerParser.validate(input);
  const schemas = contract.components.schemas;

  assert.equal(contract['x-campusflow-implementation-status'], 'planned');
  assert.ok(Object.keys(contract.paths).length > 50);
  assert.deepEqual(schemas.GlobalRole.enum, ['STUDENT', 'MENTOR', 'ADMIN']);
  assert.deepEqual(schemas.MilestoneStatus.enum, ['NOT_STARTED', 'IN_PROGRESS', 'COMPLETED']);
  assert.deepEqual(schemas.MembershipRequestKind.enum, ['JOIN_REQUEST', 'INVITATION']);
  assert.deepEqual(schemas.MembershipRequestStatus.enum, ['PENDING', 'ACCEPTED', 'REJECTED', 'CANCELLED']);
  assert.deepEqual(Object.keys(schemas.FieldError.properties).sort(), ['field', 'code'].sort());
  assert.equal(schemas.ApiProblem.properties.parameters.additionalProperties.type, 'string');
  assert.equal(schemas.ProjectFilter.properties.mentorAssigned.type, 'boolean');
  assert.equal(schemas.ProjectFilter.required?.includes('mentorAssigned') ?? false, false);
  const searchProjects = contract.paths['/api/projects'].get;
  const mentorAssignedParameter = searchProjects.parameters.find(parameter => parameter.name === 'mentorAssigned');
  assert.equal(mentorAssignedParameter.in, 'query');
  assert.equal(mentorAssignedParameter.required ?? false, false);
  assert.equal(mentorAssignedParameter.schema.type, 'boolean');
  assert.match(searchProjects.description, /AND.*before count\/page/i);

  const scoreLimits = { ideaScore: 15, implementationScore: 30, taskScore: 20, technicalScore: 20, presentationScore: 15 };
  assert.equal(schemas.EvaluationRequest.additionalProperties, false);
  assert.deepEqual(
    Object.keys(schemas.EvaluationRequest.properties).sort(),
    [...Object.keys(scoreLimits), 'feedback', 'expectedVersion'].sort(),
  );
  for (const [name, maximum] of Object.entries(scoreLimits)) {
    assert.equal(schemas.EvaluationRequest.properties[name].maximum, maximum);
  }
  assert.equal(schemas.EvaluationDTO.properties.totalScore.readOnly, true);
  assert.deepEqual(
    Object.keys(schemas.TeamCardDTO.properties).sort(),
    ['teamId', 'name', 'memberNames', 'memberCount', 'categoryNames', 'mentorNames', 'teamActivity'].sort(),
  );
  for (const name of ['password', 'passwordHash', 'payloadJson', 'eventKey', 'storageKey', 'totalScore']) {
    assert.equal(name in schemas.NotificationDTO.properties, false);
    assert.equal(name in schemas.AttachmentDTO.properties, false);
  }
  for (const name of ['RegisterRequest', 'LoginRequest', 'AdminUserCreateRequest']) {
    assert.equal(schemas[name].properties.password['x-maxUtf8Bytes'], 72);
    assert.equal(schemas[name].properties.password.writeOnly, true);
  }
  for (const [name, schema] of Object.entries(schemas)) {
    if (name.endsWith('Draft') || name.endsWith('Request')) {
      assert.equal(schema.additionalProperties, false, `${name} must be an allow-list`);
    }
  }
  const generated = await readFile(output, 'utf8');
  assert.match(generated, /export type TeamCardDTO =/);
  assert.match(generated, /mentorAssigned\?: boolean/);
  await invoke('check', input, output);
});
