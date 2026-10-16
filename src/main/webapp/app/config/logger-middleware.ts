/* eslint no-console: off */
export default () => next => action => {
  if (DEVELOPMENT) {
    // Action payloads and metadata may contain credentials or JWTs.
    console.debug(action.type);
  }

  return next(action);
};
