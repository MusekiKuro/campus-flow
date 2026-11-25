import { describe, expect, it } from 'vitest';
import { createEntitySlice, isFulfilledAction, isPendingAction, isRejectedAction, serializeAxiosError } from './reducer.utils';

describe('shared reducer helpers', () => {
  it('recognizes the lifecycle of asynchronous actions', () => {
    expect(isPendingAction({ type: 'entity/load/pending' })).toBe(true);
    expect(isFulfilledAction({ type: 'entity/load/fulfilled' })).toBe(true);
    expect(isRejectedAction({ type: 'entity/load/rejected' })).toBe(true);
    expect(isRejectedAction({ type: 'entity/load/fulfilled' })).toBe(false);
  });

  it('preserves useful error details without copying unrelated data', () => {
    expect(serializeAxiosError({ message: 'failed', code: 'E_FAIL', extra: 'ignored' })).toEqual({ message: 'failed', code: 'E_FAIL' });
    expect(serializeAxiosError('offline')).toEqual({ message: 'offline' });
    const axiosError = { isAxiosError: true, message: 'request failed', response: { status: 403 } };
    expect(serializeAxiosError(axiosError)).toBe(axiosError);
  });

  it('clears loading flags after a rejected request and resets to the initial state', () => {
    const initialState = { loading: true, updating: true, updateSuccess: true, errorMessage: 'old', entities: [], entity: { id: 1 } };
    const slice = createEntitySlice({ name: 'test', initialState });
    const failed = slice.reducer(initialState, { type: 'test/update/rejected' });
    expect(failed).toMatchObject({ loading: false, updating: false, updateSuccess: false, errorMessage: null });
    expect(slice.reducer(failed, slice.actions.reset())).toEqual(initialState);
  });

  it('allows a slice to opt out of shared rejection handling', () => {
    const initialState = { loading: true, updating: true, updateSuccess: false, errorMessage: 'kept', entities: [], entity: { id: 1 } };
    const slice = createEntitySlice({ name: 'test', initialState, skipRejectionHandling: true });
    expect(slice.reducer(initialState, { type: 'test/update/rejected' })).toEqual(initialState);
  });
});
