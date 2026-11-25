import { describe, expect, it } from 'vitest';
import loadingBar, { hideLoading, showLoading } from './loading-bar';

describe('loading indicator', () => {
  it('tracks concurrent operations and never decrements below zero', () => {
    let state = loadingBar(undefined, { type: '@@init' });
    state = loadingBar(state, showLoading());
    state = loadingBar(state, showLoading());
    expect(state.count).toBe(2);
    state = loadingBar(state, hideLoading());
    expect(state.count).toBe(1);
    state = loadingBar(state, hideLoading());
    state = loadingBar(state, hideLoading());
    expect(state.count).toBe(0);
  });
});
