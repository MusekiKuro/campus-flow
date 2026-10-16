export const MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024;

const supportedExtensions = new Set(['pdf', 'docx', 'pptx', 'png', 'jpg', 'jpeg', 'zip']);

export type AttachmentFileError = 'empty' | 'tooLarge' | 'unsupported';

export const attachmentFileError = (file: Pick<File, 'name' | 'size' | 'type'>): AttachmentFileError | undefined => {
  if (file.size === 0) return 'empty';
  if (file.size > MAX_ATTACHMENT_BYTES) return 'tooLarge';
  const extension = file.name.split(/[\\/]/).at(-1)?.split('.').at(-1)?.toLowerCase();
  return extension && supportedExtensions.has(extension) ? undefined : 'unsupported';
};

export const canDeleteAttachment = (uploadedById: number, accountId: number | undefined, role: string | undefined): boolean =>
  role === 'ADMIN' || (accountId !== undefined && uploadedById === accountId);
