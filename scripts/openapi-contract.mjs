import { writeSync } from 'node:fs';
import { mkdtemp, mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import SwaggerParser from '@apidevtools/swagger-parser';
import { createClient } from '@hey-api/openapi-ts';
import { ESLint } from 'eslint';
import * as prettier from 'prettier';
import tseslint from 'typescript-eslint';

async function generateTypes(input, output) {
  const document = await SwaggerParser.parse(input);
  await SwaggerParser.validate(document, { resolve: { file: false, http: false } });
  const temporaryDirectory = await mkdtemp(join(tmpdir(), 'campusflow-api-types-'));
  try {
    await createClient({
      input,
      output: { path: temporaryDirectory, entryFile: false },
      parser: { validate_EXPERIMENTAL: true },
      plugins: [{ name: '@hey-api/typescript', definitions: { case: 'preserve' } }],
    });
    const generated = await readFile(join(temporaryDirectory, 'types.gen.ts'), 'utf8');
    const config = (await prettier.resolveConfig(output)) ?? {};
    const formatted = await prettier.format(generated, { ...config, filepath: output });
    const eslint = new ESLint({
      fix: true,
      overrideConfigFile: true,
      overrideConfig: [
        {
          files: ['**/*.ts'],
          languageOptions: { parser: tseslint.parser },
          plugins: { '@typescript-eslint': tseslint.plugin },
          rules: { '@typescript-eslint/array-type': 'error' },
        },
      ],
    });
    const [linted] = await eslint.lintText(formatted, {
      filePath: resolve('src/main/webapp/app/shared/api/campusflow.ts'),
    });
    if (linted.errorCount > 0) throw new Error(`generated types failed ESLint validation: ${output}`);
    return linted.output ?? formatted;
  } finally {
    await rm(temporaryDirectory, { recursive: true, force: true });
  }
}

async function main() {
  const [mode, inputArg = 'docs/api/campusflow.openapi.yaml', outputArg = 'src/main/webapp/app/shared/api/campusflow.ts'] =
    process.argv.slice(2);
  if (!['generate', 'check'].includes(mode) || process.argv.length > 5) {
    throw new Error('usage: openapi-contract.mjs generate|check [input.yaml] [output.ts]');
  }

  const input = resolve(inputArg);
  const output = resolve(outputArg);
  const generated = await generateTypes(input, output);
  if (mode === 'check') {
    const saved = await readFile(output, 'utf8');
    if (saved !== generated) throw new Error(`generated types are out of date: ${output}`);
    writeSync(1, `Canonical OpenAPI types match ${output}\n`);
    return;
  }

  await mkdir(dirname(output), { recursive: true });
  await writeFile(output, generated);
  writeSync(1, `Canonical OpenAPI types written to ${output}\n`);
}

main().catch(error => {
  writeSync(2, `OpenAPI contract: ${error.message}\n`);
  process.exitCode = 1;
});
