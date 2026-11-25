import axios from 'axios';

const parseFilename = (header: string | undefined, fallback: string): string => {
  if (!header) return fallback;
  const match = /filename\*?=(?:UTF-8''|"?)([^";\n]+)"?/i.exec(header);
  if (!match?.[1]) return fallback;
  try {
    return decodeURIComponent(match[1].trim());
  } catch {
    return match[1].trim();
  }
};

/** Download a CSV endpoint as a Blob using the authenticated axios client. */
export const downloadCsvExport = async (
  url: string,
  params: Record<string, string | number | undefined>,
  fallbackFilename: string,
): Promise<void> => {
  const cleanParams = Object.fromEntries(Object.entries(params).filter(([, value]) => value !== undefined && value !== ''));
  const response = await axios.get<Blob>(url, { params: cleanParams, responseType: 'blob' });
  const headers = response.headers as Record<string, string | undefined> | undefined;
  const filename = parseFilename(headers?.['content-disposition'], fallbackFilename);
  const objectUrl = URL.createObjectURL(response.data);
  try {
    const link = document.createElement('a');
    link.href = objectUrl;
    link.download = filename;
    document.body.append(link);
    link.click();
    link.remove();
  } finally {
    URL.revokeObjectURL(objectUrl);
  }
};
