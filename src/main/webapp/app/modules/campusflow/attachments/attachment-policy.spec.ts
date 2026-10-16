import { describe, expect, it } from 'vitest';
import { attachmentFileError, MAX_ATTACHMENT_BYTES } from './attachment-policy';

describe('attachment upload convenience checks', () => {
  it.each([
    ['report.pdf', 'application/pdf'],
    ['draft.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'],
    ['slides.pptx', 'application/vnd.openxmlformats-officedocument.presentationml.presentation'],
    ['image.png', 'image/png'],
    ['photo.jpg', 'image/jpeg'],
    ['archive.zip', 'application/zip'],
  ])('accepts %s at the inclusive size boundary', (name, type) => {
    expect(attachmentFileError({ name, size: MAX_ATTACHMENT_BYTES, type })).toBeUndefined();
  });

  it('rejects a file one byte over the inclusive maximum', () => {
    expect(attachmentFileError({ name: 'large.pdf', size: MAX_ATTACHMENT_BYTES + 1, type: 'application/pdf' })).toBe('tooLarge');
  });

  it('rejects empty files before sending them to the server', () => {
    expect(attachmentFileError({ name: 'empty.zip', size: 0, type: 'application/zip' })).toBe('empty');
  });

  it('rejects unsupported names and does not pretend the browser check replaces server inspection', () => {
    expect(attachmentFileError({ name: 'notes.txt', size: 10, type: 'text/plain' })).toBe('unsupported');
    expect(attachmentFileError({ name: 'notes.pdf', size: 10, type: '' })).toBeUndefined();
  });
});
