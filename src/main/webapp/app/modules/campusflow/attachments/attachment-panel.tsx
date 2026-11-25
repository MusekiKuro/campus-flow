import React, { useCallback, useEffect, useRef, useState } from 'react';
import axios from 'axios';
import { useAppSelector } from 'app/config/store';
import type { AttachmentDTO, Locale, ProjectDTO } from 'app/shared/api/campusflow';
import { getAuthSessionIdentity, isAuthSessionIdentityCurrent } from 'app/shared/reducers/auth-session';
import { requestState, type RequestState as ApiState } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { formatDate } from '../shared/locale';
import { attachmentApi } from './attachment-api';
import { attachmentText, type AttachmentCopyKey } from './attachment-copy';
import { attachmentFileError, canDeleteAttachment, type AttachmentFileError } from './attachment-policy';
import './attachments.scss';

type UploadResolution = { reason: 'conflict' | 'unknown'; reconciled: boolean };
type DeleteResolution = { id: number; reason: 'conflict' | 'unknown'; reconciled: boolean; missing?: boolean };

export type AttachmentPanelProps = {
  project: ProjectDTO;
  taskId?: number;
  canWrite?: boolean;
  onChanged?: () => void;
};

const errorStatus = (error: unknown): number | undefined =>
  axios.isAxiosError(error) && typeof error.response?.status === 'number' ? error.response.status : undefined;

const errorCode = (error: unknown): string | undefined => {
  if (!axios.isAxiosError(error)) return undefined;
  const code: unknown = error.response?.data?.code;
  return typeof code === 'string' ? code : undefined;
};

const formatSize = (size: number, locale: Locale): string =>
  `${new Intl.NumberFormat(locale).format(size)} ${attachmentText(locale, 'bytes')}`;

const uploaderName = (attachment: AttachmentDTO): string => `${attachment.uploadedBy.firstName} ${attachment.uploadedBy.lastName}`.trim();

export const AttachmentPanel = ({ project, taskId, canWrite = false, onChanged }: AttachmentPanelProps) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const contextKey = `${accountId ?? 'anonymous'}:${role ?? 'unknown'}:${project.id}:${taskId ?? 'project'}`;
  const contextKeyRef = useRef(contextKey);
  contextKeyRef.current = contextKey;
  const inputRef = useRef<HTMLInputElement>(null);
  const readAbortRef = useRef<AbortController | undefined>(undefined);
  const writeAbortRef = useRef<AbortController | undefined>(undefined);
  const downloadAbortRef = useRef<AbortController | undefined>(undefined);
  const writeLockRef = useRef(false);
  const downloadLockRef = useRef(false);
  const [items, setItems] = useState<AttachmentDTO[]>([]);
  const [itemsContext, setItemsContext] = useState('');
  const [listState, setListState] = useState<ApiState>('loading');
  const [selectedFileState, setSelectedFileState] = useState<{ file: File; context: string }>();
  const selectedFile = selectedFileState?.context === contextKey ? selectedFileState.file : undefined;
  const [selectedError, setSelectedError] = useState<AttachmentFileError>();
  const [uploadBusy, setUploadBusy] = useState(false);
  const [uploadResolution, setUploadResolution] = useState<UploadResolution>();
  const [deleteBusyId, setDeleteBusyId] = useState<number>();
  const [deleteResolution, setDeleteResolution] = useState<DeleteResolution>();
  const [downloadBusyId, setDownloadBusyId] = useState<number>();
  const [downloadError, setDownloadError] = useState(false);
  const [writeNotice, setWriteNotice] = useState<AttachmentCopyKey>();
  const [writeDeniedContext, setWriteDeniedContext] = useState('');

  const readAttachments = useCallback(async (): Promise<{ ok: true; items: AttachmentDTO[] } | { ok: false }> => {
    const key = contextKey;
    const identity = getAuthSessionIdentity();
    const controller = new AbortController();
    readAbortRef.current?.abort();
    readAbortRef.current = controller;
    setItems([]);
    setItemsContext('');
    setListState('loading');
    try {
      const result = await attachmentApi.list(project.id, taskId, controller.signal);
      if (controller.signal.aborted || contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return { ok: false };
      const scoped = taskId === undefined ? result : result.filter(item => item.taskId === taskId);
      setItems(scoped);
      setItemsContext(key);
      setListState(scoped.length ? 'ready' : 'empty');
      return { ok: true, items: scoped };
    } catch (error) {
      if (controller.signal.aborted || contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return { ok: false };
      setItems([]);
      setItemsContext(key);
      setListState(requestState(error));
      return { ok: false };
    }
  }, [contextKey, project.id, taskId]);

  useEffect(() => {
    setItems([]);
    setItemsContext('');
    setListState('loading');
    setSelectedFileState(undefined);
    setSelectedError(undefined);
    setUploadResolution(undefined);
    setDeleteResolution(undefined);
    setDeleteBusyId(undefined);
    setDownloadBusyId(undefined);
    setDownloadError(false);
    setWriteNotice(undefined);
    setWriteDeniedContext('');
    writeLockRef.current = false;
    downloadLockRef.current = false;
    if (inputRef.current) inputRef.current.value = '';
    void readAttachments();
    return () => {
      readAbortRef.current?.abort();
      writeAbortRef.current?.abort();
      downloadAbortRef.current?.abort();
    };
  }, [contextKey, readAttachments]);

  const writableStatus = project.status !== 'REVIEW' && project.status !== 'COMPLETED';
  const writeAllowed = Boolean(canWrite && writableStatus && writeDeniedContext !== contextKey);
  useEffect(() => {
    if (writeAllowed) return;
    setSelectedFileState(undefined);
    setSelectedError(undefined);
    setUploadResolution(undefined);
    if (inputRef.current) inputRef.current.value = '';
  }, [contextKey, writeAllowed]);
  const visibleItems = itemsContext === contextKey ? items : [];
  const projectItems = taskId === undefined ? visibleItems.filter(item => item.taskId === undefined) : [];
  const taskItems = taskId === undefined ? visibleItems.filter(item => item.taskId !== undefined) : visibleItems;
  const tr = (key: AttachmentCopyKey, replacements?: Record<string, string | number>) => attachmentText(locale, key, replacements);

  const handleAccessLoss = async (key: string, identity: ReturnType<typeof getAuthSessionIdentity>) => {
    if (contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return;
    setItems([]);
    setItemsContext('');
    await readAttachments();
  };

  const selectFile = (file: File | undefined) => {
    setWriteNotice(undefined);
    setDownloadError(false);
    setUploadResolution(undefined);
    setSelectedFileState(file ? { file, context: contextKey } : undefined);
    setSelectedError(file ? attachmentFileError(file) : undefined);
  };

  const clearSelectedFile = () => {
    selectFile(undefined);
    if (inputRef.current) inputRef.current.value = '';
  };

  const uploadSelected = async (explicitResolution = false) => {
    const file = selectedFile;
    if (
      !file ||
      !writeAllowed ||
      selectedError ||
      writeLockRef.current ||
      (uploadResolution && (!uploadResolution.reconciled || !explicitResolution))
    )
      return;
    const key = contextKey;
    const identity = getAuthSessionIdentity();
    const controller = new AbortController();
    readAbortRef.current?.abort();
    writeAbortRef.current?.abort();
    writeAbortRef.current = controller;
    writeLockRef.current = true;
    setUploadBusy(true);
    setWriteNotice(undefined);
    setUploadResolution(undefined);
    try {
      const created = await attachmentApi.upload(project.id, file, taskId, controller.signal);
      if (controller.signal.aborted || contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return;
      setItems(previous => [created, ...previous.filter(item => item.id !== created.id)]);
      setItemsContext(key);
      setListState('ready');
      setSelectedFileState(undefined);
      setSelectedError(undefined);
      setUploadResolution(undefined);
      if (inputRef.current) inputRef.current.value = '';
      setWriteNotice('uploadComplete');
      void readAttachments();
      onChanged?.();
    } catch (error) {
      if (controller.signal.aborted || contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return;
      const status = errorStatus(error);
      const code = errorCode(error);
      if (status === 507 && code === 'attachment.storageQuotaExceeded') setWriteNotice('storageQuotaExceeded');
      else if (status === 507 && code === 'attachment.storageSpaceLow') setWriteNotice('storageSpaceLow');
      else if (status === 503 && code === 'attachment.storageBusy') setWriteNotice('storageBusy');
      else if (status === 503 && code === 'attachment.storageUnavailable') setWriteNotice('storageUnavailable');
      else if (status === 409) setUploadResolution({ reason: 'conflict', reconciled: false });
      else if (status === undefined || status >= 500) setUploadResolution({ reason: 'unknown', reconciled: false });
      else if (status === 401 || status === 403 || status === 404) {
        setWriteDeniedContext(key);
        setWriteNotice('uploadDenied');
        await handleAccessLoss(key, identity);
      } else if (status === 413) setSelectedError('tooLarge');
      else if (status === 400) setWriteNotice('uploadInvalid');
      else setWriteNotice('uploadError');
    } finally {
      if (contextKeyRef.current === key && isAuthSessionIdentityCurrent(identity)) {
        writeLockRef.current = false;
        setUploadBusy(false);
      }
    }
  };

  const reconcileUpload = async () => {
    if (!uploadResolution || uploadResolution.reconciled) return;
    const result = await readAttachments();
    if (result.ok) setUploadResolution(previous => (previous ? { ...previous, reconciled: true } : previous));
  };

  const deleteAttachment = async (item: AttachmentDTO) => {
    if (
      !writeAllowed ||
      !canDeleteAttachment(item.uploadedBy.id, accountId, role) ||
      writeLockRef.current ||
      (deleteResolution && (deleteResolution.id !== item.id || !deleteResolution.reconciled))
    )
      return;
    const key = contextKey;
    const identity = getAuthSessionIdentity();
    const controller = new AbortController();
    readAbortRef.current?.abort();
    writeAbortRef.current?.abort();
    writeAbortRef.current = controller;
    writeLockRef.current = true;
    setDeleteBusyId(item.id);
    setWriteNotice(undefined);
    setDeleteResolution(undefined);
    try {
      await attachmentApi.remove(item.id, item.version, controller.signal);
      if (controller.signal.aborted || contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return;
      setItems(previous => previous.filter(current => current.id !== item.id));
      setWriteNotice('deleteComplete');
      setDeleteResolution(undefined);
      onChanged?.();
    } catch (error) {
      if (controller.signal.aborted || contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return;
      const status = errorStatus(error);
      if (status === 409) setDeleteResolution({ id: item.id, reason: 'conflict', reconciled: false });
      else if (status === undefined || status >= 500) setDeleteResolution({ id: item.id, reason: 'unknown', reconciled: false });
      else if (status === 401 || status === 403 || status === 404) {
        setWriteDeniedContext(key);
        setWriteNotice('deleteDenied');
        await handleAccessLoss(key, identity);
      } else setWriteNotice('deleteError');
    } finally {
      if (contextKeyRef.current === key && isAuthSessionIdentityCurrent(identity)) {
        writeLockRef.current = false;
        setDeleteBusyId(undefined);
      }
    }
  };

  const reconcileDelete = async () => {
    if (!deleteResolution || deleteResolution.reconciled) return;
    const targetId = deleteResolution.id;
    const result = await readAttachments();
    if (result.ok) {
      setDeleteResolution(previous =>
        previous?.id === targetId ? { ...previous, reconciled: true, missing: !result.items.some(item => item.id === targetId) } : previous,
      );
    }
  };

  const downloadAttachment = async (item: AttachmentDTO) => {
    if (downloadLockRef.current) return;
    const key = contextKey;
    const identity = getAuthSessionIdentity();
    const controller = new AbortController();
    downloadAbortRef.current?.abort();
    downloadAbortRef.current = controller;
    downloadLockRef.current = true;
    setDownloadBusyId(item.id);
    setDownloadError(false);
    try {
      const { blob, filename } = await attachmentApi.download(item.id, controller.signal);
      if (controller.signal.aborted || contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return;
      const objectUrl = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = objectUrl;
      link.download = filename;
      link.hidden = true;
      try {
        document.body.append(link);
        link.click();
      } finally {
        link.remove();
        window.setTimeout(() => URL.revokeObjectURL(objectUrl), 0);
      }
    } catch (error) {
      if (controller.signal.aborted || contextKeyRef.current !== key || !isAuthSessionIdentityCurrent(identity)) return;
      setDownloadError(true);
      if ([401, 403, 404].includes(errorStatus(error) ?? 0)) await handleAccessLoss(key, identity);
    } finally {
      if (contextKeyRef.current === key && isAuthSessionIdentityCurrent(identity)) {
        downloadLockRef.current = false;
        setDownloadBusyId(undefined);
      }
    }
  };

  const renderItems = (group: AttachmentDTO[]) => (
    <ul className="cf-attachment-list">
      {group.map(item => {
        const mayDelete = writeAllowed && canDeleteAttachment(item.uploadedBy.id, accountId, role);
        const unresolvedAnotherDelete = Boolean(deleteResolution && deleteResolution.id !== item.id);
        const deleteDisabled =
          !mayDelete ||
          deleteBusyId === item.id ||
          unresolvedAnotherDelete ||
          Boolean(deleteResolution?.id === item.id && (!deleteResolution.reconciled || deleteResolution.missing));
        return (
          <li key={item.id} className="cf-attachment-row">
            <div className="cf-attachment-file">
              <h3>{item.fileName}</h3>
              {taskId === undefined && item.taskId !== undefined && (
                <p className="cf-attachment-context">{tr('taskContext', { id: item.taskId })}</p>
              )}
            </div>
            <dl className="cf-attachment-metadata">
              <div>
                <dt>{tr('size')}</dt>
                <dd>{formatSize(item.sizeBytes, locale)}</dd>
              </div>
              <div>
                <dt>{tr('uploadedBy')}</dt>
                <dd>{uploaderName(item)}</dd>
              </div>
              <div>
                <dt>{tr('uploadedAt')}</dt>
                <dd>
                  <time dateTime={item.uploadedAt}>{formatDate(item.uploadedAt, locale)}</time>
                </dd>
              </div>
            </dl>
            <div className="cf-attachment-actions">
              <button
                type="button"
                className="cf-attachment-secondary"
                aria-label={`${tr('download')} ${item.fileName}`}
                disabled={downloadBusyId !== undefined}
                onClick={() => void downloadAttachment(item)}
              >
                {downloadBusyId === item.id ? tr('loading') : tr('download')}
              </button>
              {mayDelete && (
                <button
                  type="button"
                  className="cf-attachment-danger"
                  aria-label={`${tr('delete')} ${item.fileName}`}
                  disabled={deleteDisabled}
                  onClick={() => void deleteAttachment(item)}
                >
                  {deleteBusyId === item.id ? tr('loading') : tr('delete')}
                </button>
              )}
            </div>
          </li>
        );
      })}
    </ul>
  );

  const listMessage = () => {
    if (listState === 'loading' && itemsContext !== contextKey) return <p role="status">{tr('loading')}</p>;
    if (listState === 'denied') return <p role="alert">{tr('noAccess')}</p>;
    if (listState === 'expired') return <p role="alert">{tr('expired')}</p>;
    if (listState === 'error' || listState === 'unknown' || listState === 'conflict') return <p role="alert">{tr('listError')}</p>;
    return null;
  };

  const showGroups = itemsContext === contextKey && (listState === 'ready' || listState === 'empty');

  const renderGroup = (title: AttachmentCopyKey, empty: AttachmentCopyKey, group: AttachmentDTO[], label: string) => (
    <section className="cf-attachment-group" aria-labelledby={label}>
      <h2 id={label}>{tr(title)}</h2>
      {group.length ? renderItems(group) : <p className="cf-attachment-empty">{tr(empty)}</p>}
    </section>
  );

  return (
    <section className="cf-attachments" aria-labelledby="cf-attachments-heading">
      <header className="cf-attachments-header">
        <div>
          <p className="cf-attachments-kicker">{taskId === undefined ? project.title : tr('taskContext', { id: taskId })}</p>
          <h2 id="cf-attachments-heading">
            <CfIcon name="file" size={24} />
            {tr('heading')}
          </h2>
        </div>
      </header>

      {writeNotice && (
        <p
          className="cf-attachment-notice"
          role={writeNotice === 'uploadComplete' || writeNotice === 'deleteComplete' ? 'status' : 'alert'}
        >
          {tr(writeNotice)}
        </p>
      )}
      {downloadError && (
        <p className="cf-attachment-notice" role="alert">
          {tr('downloadError')}
        </p>
      )}
      {listMessage()}

      {deleteResolution && (
        <div className="cf-attachment-resolution" role="alert">
          <p>{tr(deleteResolution.reason === 'conflict' ? 'deleteConflict' : 'deleteUnknown')}</p>
          {deleteResolution.reconciled ? (
            <p>{tr(deleteResolution.missing ? 'deleteMissing' : 'deleteReconciled')}</p>
          ) : (
            <button type="button" className="cf-attachment-secondary" onClick={() => void reconcileDelete()}>
              {tr('reloadDelete')}
            </button>
          )}
        </div>
      )}

      {uploadResolution && (
        <div className="cf-attachment-resolution" role="alert">
          <p>{tr(uploadResolution.reason === 'conflict' ? 'uploadConflict' : 'uploadUnknown')}</p>
          {uploadResolution.reconciled ? (
            <>
              <p>{tr('uploadReconciled')}</p>
              <button type="button" className="cf-attachment-primary" disabled={uploadBusy} onClick={() => void uploadSelected(true)}>
                {tr('retryUpload')}
              </button>
              <button type="button" className="cf-attachment-secondary" disabled={uploadBusy} onClick={clearSelectedFile}>
                {tr('discardSelected')}
              </button>
            </>
          ) : (
            <button type="button" className="cf-attachment-secondary" onClick={() => void reconcileUpload()}>
              {tr('reloadUpload')}
            </button>
          )}
        </div>
      )}

      {showGroups && taskId === undefined ? (
        <>
          {renderGroup('projectFiles', 'noProjectFiles', projectItems, 'cf-project-files-heading')}
          {renderGroup('taskFiles', 'noTaskFiles', taskItems, 'cf-task-files-heading')}
        </>
      ) : showGroups ? (
        renderGroup('taskFiles', 'noTaskFiles', taskItems, 'cf-task-files-heading')
      ) : null}

      {writeAllowed ? (
        <form
          className="cf-attachment-upload"
          onSubmit={event => {
            event.preventDefault();
            void uploadSelected();
          }}
        >
          <h2>{tr('uploadFile')}</h2>
          <label htmlFor="cf-attachment-input">{tr('chooseFile')}</label>
          <input
            ref={inputRef}
            id="cf-attachment-input"
            type="file"
            accept=".pdf,.docx,.pptx,.png,.jpg,.jpeg,.zip"
            aria-invalid={Boolean(selectedError)}
            aria-describedby={selectedError ? 'cf-attachment-file-error' : 'cf-attachment-upload-help'}
            disabled={uploadBusy || Boolean(uploadResolution)}
            onChange={event => selectFile(event.currentTarget.files?.[0])}
          />
          <p id="cf-attachment-upload-help">{tr('uploadHelp')}</p>
          {selectedFile && (
            <p className="cf-attachment-selected">
              <span>{tr('selected')}: </span>
              <strong>{selectedFile.name}</strong>
              <span> — {formatSize(selectedFile.size, locale)}</span>
            </p>
          )}
          {selectedError && (
            <p id="cf-attachment-file-error" className="cf-attachment-error" role="alert">
              {tr(selectedError === 'empty' ? 'emptyFile' : selectedError)}
            </p>
          )}
          <div className="cf-attachment-upload-actions">
            <button
              type="submit"
              className="cf-attachment-primary"
              disabled={!selectedFile || Boolean(selectedError) || uploadBusy || Boolean(uploadResolution)}
            >
              {uploadBusy ? tr('loading') : tr('uploadFile')}
            </button>
            {selectedFile && (
              <button type="button" className="cf-attachment-secondary" disabled={uploadBusy} onClick={clearSelectedFile}>
                {tr('cancel')}
              </button>
            )}
          </div>
        </form>
      ) : (
        <p className="cf-attachment-readonly">{tr('uploadUnavailable')}</p>
      )}
    </section>
  );
};
