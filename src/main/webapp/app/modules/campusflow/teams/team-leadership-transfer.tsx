import React, { useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { AccountDTO, Locale, TeamDTO, TeamMemberDTO } from 'app/shared/api/campusflow';
import { requestState } from '../shared/api-client';
import { message, type MessageKey } from '../shared/locale';
import { teamApi } from './team-api';

type TransferOperation = {
  successorId: number;
  successorName: string;
  expectedVersion: number;
  messageKey?: MessageKey;
  unknown?: boolean;
};

type Props = {
  team?: TeamDTO;
  members: TeamMemberDTO[];
  accountId?: number;
  accountRole?: AccountDTO['role'];
  viewKey: string;
  actionsReady: boolean;
  disabled: boolean;
  captureCurrentView: () => () => boolean;
  refreshSnapshot: () => Promise<TeamDTO | undefined>;
  onBusyChange: (busy: boolean) => void;
};

const apiProblemCode = (error: unknown): string | undefined => {
  if (!error || typeof error !== 'object') return undefined;
  const response = (error as { response?: { data?: { code?: unknown } } }).response;
  return typeof response?.data?.code === 'string' ? response.data.code : undefined;
};

export const TeamLeadershipTransfer = ({
  team,
  members,
  accountId,
  accountRole,
  viewKey,
  actionsReady,
  disabled,
  captureCurrentView,
  refreshSnapshot,
  onBusyChange,
}: Props) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [successorId, setSuccessorId] = useState('');
  const [confirming, setConfirming] = useState(false);
  const [needsReadback, setNeedsReadback] = useState(false);
  const [operation, setOperation] = useState<TransferOperation>();
  const [messageKey, setMessageKey] = useState<MessageKey>();
  const [messageName, setMessageName] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const busyRef = useRef(false);
  const currentMembers = members.filter(member => member.role === 'MEMBER');
  const selected = currentMembers.find(member => member.user.id === Number(successorId));
  const selectedName = selected ? `${selected.user.firstName} ${selected.user.lastName}`.trim() : '';
  const isLeader = !!team && team.leaderId === accountId;
  const mayTransfer = accountRole === 'STUDENT' && isLeader && !team?.closedAt;

  useEffect(() => {
    setSuccessorId('');
    setConfirming(false);
    setNeedsReadback(false);
    setOperation(undefined);
    setMessageKey(undefined);
    setMessageName('');
    setSubmitting(false);
    busyRef.current = false;
  }, [viewKey]);

  const readback = async (currentOperation = operation, fromWrite = false) => {
    if (!currentOperation || (!fromWrite && busyRef.current)) return;
    const current = captureCurrentView();
    if (!fromWrite) {
      busyRef.current = true;
      setSubmitting(true);
      onBusyChange(true);
    }
    setNeedsReadback(true);
    try {
      const freshTeam = await refreshSnapshot();
      if (!current()) return;
      if (!freshTeam) {
        setNeedsReadback(true);
        setMessageKey('teamTransferUnknown');
        setMessageName('');
        return;
      }
      setNeedsReadback(false);
      setConfirming(false);
      setOperation(undefined);
      if (freshTeam.leaderId === currentOperation.successorId) {
        setSuccessorId('');
        setMessageKey('teamTransferSuccess');
        setMessageName(currentOperation.successorName);
      } else if (freshTeam.leaderId !== accountId) {
        setMessageKey('teamTransferLeadershipChanged');
        setMessageName('');
      } else if (currentOperation.unknown) {
        setMessageKey('teamTransferNotApplied');
        setMessageName('');
      } else {
        setMessageKey(currentOperation.messageKey || 'teamTransferVersionConflict');
        setMessageName('');
      }
    } catch {
      if (!current()) return;
      setNeedsReadback(true);
      setMessageKey('teamTransferUnknown');
      setMessageName('');
    } finally {
      if (!fromWrite && current()) {
        busyRef.current = false;
        setSubmitting(false);
        onBusyChange(false);
      }
    }
  };

  const confirmTransfer = async () => {
    if (
      !team ||
      accountRole !== 'STUDENT' ||
      team.leaderId !== accountId ||
      team.closedAt ||
      !confirming ||
      needsReadback ||
      disabled ||
      busyRef.current ||
      !selected
    )
      return;
    const next: TransferOperation = {
      successorId: selected.user.id,
      successorName: selectedName,
      expectedVersion: team.version,
    };
    const current = captureCurrentView();
    busyRef.current = true;
    setSubmitting(true);
    setConfirming(false);
    setMessageKey(undefined);
    onBusyChange(true);
    try {
      await teamApi.transferLeadership(team.id, next.successorId, next.expectedVersion);
      if (!current()) return;
      setOperation(next);
      setNeedsReadback(true);
      setMessageKey('teamTransferUnknown');
      await readback(next, true);
    } catch (error) {
      if (!current()) return;
      if (requestState(error, true) === 'conflict') {
        const code = apiProblemCode(error);
        const conflictMessage: MessageKey =
          code === 'state.conflict'
            ? 'teamTransferProjectReviewBlocked'
            : code === 'membership.assignedTasks'
              ? 'teamTransferAssignedTasks'
              : code === 'membership.successorUnavailable'
                ? 'teamTransferSuccessorUnavailable'
                : 'teamTransferVersionConflict';
        setOperation({ ...next, messageKey: conflictMessage });
        setNeedsReadback(true);
        setMessageKey(conflictMessage);
        setMessageName(next.successorName);
      } else if (requestState(error, true) === 'unknown') {
        const unknown = { ...next, unknown: true };
        setOperation(unknown);
        setNeedsReadback(true);
        setMessageKey('teamTransferUnknown');
        setMessageName('');
        await readback(unknown, true);
      } else {
        setMessageKey('teamTransferError');
        setOperation(undefined);
        setNeedsReadback(false);
      }
    } finally {
      if (current()) {
        busyRef.current = false;
        setSubmitting(false);
        onBusyChange(false);
      }
    }
  };

  return (
    <>
      {messageKey && (
        <p role={messageKey === 'teamTransferSuccess' || messageKey === 'teamTransferNotApplied' ? 'status' : 'alert'}>
          {message(locale, messageKey).replace('{name}', messageName)}
        </p>
      )}
      {needsReadback && (
        <button type="button" className="cf-link-button" disabled={submitting || disabled} onClick={() => void readback()}>
          {message(locale, 'teamTransferReadback')}
        </button>
      )}
      {team && mayTransfer && (
        <section className="cf-team-section cf-team-transfer">
          <h2>{message(locale, 'teamTransferTitle')}</h2>
          {currentMembers.length === 0 ? (
            <p>{message(locale, 'teamTransferNoActiveSuccessors')}</p>
          ) : (
            <>
              <label htmlFor="cf-team-successor">{message(locale, 'teamTransferSuccessor')}</label>
              <select
                id="cf-team-successor"
                value={successorId}
                disabled={!actionsReady || disabled || submitting || needsReadback}
                onChange={event => setSuccessorId(event.target.value)}
              >
                <option value="">{message(locale, 'teamTransferChooseMember')}</option>
                {successorId && !selected && (
                  <option value={successorId}>{message(locale, 'teamTransferSuccessorUnavailableOption')}</option>
                )}
                {currentMembers.map(member => (
                  <option key={member.id} value={member.user.id}>
                    {member.user.firstName} {member.user.lastName}
                  </option>
                ))}
              </select>
              {!confirming ? (
                <button
                  type="button"
                  disabled={!actionsReady || disabled || submitting || needsReadback || !selected}
                  onClick={() => setConfirming(true)}
                >
                  {message(locale, 'teamTransferStart')}
                </button>
              ) : (
                <div className="cf-membership-confirmation" role="group" aria-label={message(locale, 'teamTransferConfirmGroup')}>
                  <p>{message(locale, 'teamTransferConfirmText').replace('{name}', selectedName)}</p>
                  <button
                    type="button"
                    disabled={!actionsReady || disabled || submitting || needsReadback}
                    onClick={() => void confirmTransfer()}
                  >
                    {message(locale, 'teamTransferConfirm')}
                  </button>
                  <button type="button" disabled={submitting || needsReadback} onClick={() => setConfirming(false)}>
                    {message(locale, 'teamTransferCancel')}
                  </button>
                </div>
              )}
            </>
          )}
        </section>
      )}
    </>
  );
};
