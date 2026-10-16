import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router';
import { Storage } from 'react-jhipster';
import type { AccountDTO, MilestoneDTO, ProjectDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { advanceAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';
import { projectApi } from '../projects/project-api';
import { milestoneApi } from '../milestones/milestone-api';
import { NotificationMilestoneTarget } from './notification-targets';

const account: AccountDTO = {
  id: 11,
  firstName: 'Aida',
  lastName: 'Leader',
  email: 'aida@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};

const milestone: MilestoneDTO = {
  id: 41,
  projectId: 7,
  title: 'Research stage',
  description: 'A restricted milestone description.',
  deadline: '2026-10-20',
  status: 'IN_PROGRESS',
  overdue: false,
  version: 1,
  createdAt: '2026-10-10T08:00:00Z',
  updatedAt: '2026-10-10T08:00:00Z',
};

const project = { id: 7 } as ProjectDTO;

const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => {
    resolve = done;
  });
  return { promise, resolve };
};

const LocationText = () => {
  const location = useLocation();
  return <output data-testid="location">{`${location.pathname}${location.search}`}</output>;
};

const renderTarget = (path = '/milestones/41') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });
  Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'session-A');
  return render(
    <Provider store={store}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route
            path="/milestones/:id"
            element={
              <>
                <NotificationMilestoneTarget />
                <LocationText />
              </>
            }
          />
          <Route path="/projects/:projectId/milestones" element={<LocationText />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );
};

afterEach(() => {
  Storage.session.remove(AUTHENTICATION_TOKEN_KEY);
  vi.restoreAllMocks();
});

describe('notification milestone target', () => {
  it('verifies the current accessible project before opening the exact milestone', async () => {
    vi.spyOn(milestoneApi, 'get').mockResolvedValue(milestone);
    vi.spyOn(projectApi, 'detail').mockResolvedValue(project);
    renderTarget();

    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/projects/7/milestones?milestoneId=41'));
    expect(milestoneApi.get).toHaveBeenCalledWith(41, expect.any(AbortSignal));
    expect(projectApi.detail).toHaveBeenCalledWith(7, expect.any(AbortSignal));
  });

  it('denies a response for a different milestone id without exposing its content', async () => {
    vi.spyOn(milestoneApi, 'get').mockResolvedValue({ ...milestone, id: 42 });
    const projectRead = vi.spyOn(projectApi, 'detail');
    renderTarget();

    expect(await screen.findByText('You do not have access to this page.')).toBeTruthy();
    expect(screen.queryByText('Research stage')).toBeNull();
    expect(screen.getByTestId('location').textContent).toBe('/milestones/41');
    expect(projectRead).not.toHaveBeenCalled();
  });

  it('does not open a milestone when its parent project is no longer accessible', async () => {
    vi.spyOn(milestoneApi, 'get').mockResolvedValue(milestone);
    vi.spyOn(projectApi, 'detail').mockRejectedValue({ isAxiosError: true, response: { status: 404 } });
    renderTarget();

    expect(await screen.findByText('You do not have access to this page.')).toBeTruthy();
    expect(screen.queryByText('Research stage')).toBeNull();
    expect(screen.getByTestId('location').textContent).toBe('/milestones/41');
  });

  it('ignores the lookup response after the same account enters a new session', async () => {
    const lookup = deferred<MilestoneDTO>();
    vi.spyOn(milestoneApi, 'get').mockReturnValue(lookup.promise);
    const projectRead = vi.spyOn(projectApi, 'detail');
    renderTarget();
    await waitFor(() => expect(milestoneApi.get).toHaveBeenCalledOnce());

    advanceAuthSessionEpoch();
    lookup.resolve(milestone);
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/milestones/41'));

    expect(projectRead).not.toHaveBeenCalled();
  });

  it('ignores the parent-project response if the session changes during the second lookup', async () => {
    const projectLookup = deferred<ProjectDTO>();
    vi.spyOn(milestoneApi, 'get').mockResolvedValue(milestone);
    vi.spyOn(projectApi, 'detail').mockReturnValue(projectLookup.promise);
    renderTarget();
    await waitFor(() => expect(projectApi.detail).toHaveBeenCalledOnce());

    advanceAuthSessionEpoch();
    projectLookup.resolve(project);
    await waitFor(() => expect(screen.getByTestId('location').textContent).toBe('/milestones/41'));

    expect(screen.queryByText('Research stage')).toBeNull();
  });

  it('does not call the API for an invalid identifier', async () => {
    const lookup = vi.spyOn(milestoneApi, 'get');
    renderTarget('/milestones/not-an-id');

    expect(await screen.findByText('You do not have access to this page.')).toBeTruthy();
    expect(lookup).not.toHaveBeenCalled();
    expect(screen.getByTestId('location').textContent).toBe('/milestones/not-an-id');
  });
});
