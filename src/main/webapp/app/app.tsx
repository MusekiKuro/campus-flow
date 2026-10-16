import './app.scss';
import 'app/modules/campusflow/campusflow.scss';
import 'app/config/dayjs';

import React, { useEffect } from 'react';
import { BrowserRouter } from 'react-router';
import { useAppDispatch } from 'app/config/store';
import AppRoutes from 'app/routes';
import ErrorBoundary from 'app/shared/error/error-boundary';
import { getSession } from 'app/shared/reducers/authentication';
import { AppShell } from 'app/modules/campusflow/shell/app-shell';

const baseHref = document.querySelector('base')?.getAttribute('href')?.replace(/\/$/, '') || '';
export const App = () => {
  const dispatch = useAppDispatch();
  useEffect(() => {
    void dispatch(getSession());
  }, [dispatch]);
  return (
    <BrowserRouter basename={baseHref}>
      <ErrorBoundary>
        <AppShell>
          <AppRoutes />
        </AppShell>
      </ErrorBoundary>
    </BrowserRouter>
  );
};
export default App;
