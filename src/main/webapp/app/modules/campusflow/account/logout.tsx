import React, { useEffect } from 'react';
import { useNavigate } from 'react-router';
import { useAppDispatch } from 'app/config/store';
import { logout } from 'app/shared/reducers/authentication';
import { RequestState } from '../shell/request-state';

export const Logout = () => {
  const dispatch = useAppDispatch();
  const navigate = useNavigate();

  useEffect(() => {
    let mounted = true;
    void dispatch(logout()).then(revoked => {
      if (mounted) navigate('/login', { replace: true, state: { logout: revoked ? 'loggedOut' : 'logoutUnknown' } });
    });
    return () => {
      mounted = false;
    };
  }, [dispatch, navigate]);

  return (
    <section className="cf-page">
      <RequestState state="loading" />
    </section>
  );
};

export default Logout;
