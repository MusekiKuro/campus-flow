export async function readJson(request) {
  const chunks = [];
  let bodyBytes = 0;
  for await (const chunk of request) {
    const buffer = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    bodyBytes += buffer.length;
    if (bodyBytes > 32 * 1024) {
      throw new RangeError('request body exceeds 32768 bytes');
    }
    chunks.push(buffer);
  }
  const body = Buffer.concat(chunks, bodyBytes).toString('utf8');
  return JSON.parse(body);
}
