// Connect: an MCP client such as a Claude connector asks to reach your
// routines, and you allow or deny it. The server sends the browser here
// from /oauth/authorize (see internal/mcp/oauth.go) and, once you answer,
// back to the client. As in RudWallet.
import { useEffect, useState } from 'react';
import { api, errorMessage, type MCPClientInfo } from '../../api';
import { t, tx } from '../../i18n';
import type { Route } from '../../router';

/** Where a sign-in started at #/connect is kept while Google sign-in leaves the page. */
const pendingKey = 'rudroutine.connect';

/** Remembers a Connect request that is waiting for the user to sign in. */
export function rememberConnect() {
  try {
    if (location.hash.startsWith('#/connect?')) sessionStorage.setItem(pendingKey, location.hash);
  } catch {
    // Without storage, Google sign-in lands on Today; the client can start again.
  }
}

/** After signing in, goes back to a Connect request the user started before. */
export function resumeConnect() {
  try {
    const pending = sessionStorage.getItem(pendingKey);
    sessionStorage.removeItem(pendingKey);
    if (pending && !location.hash.startsWith('#/connect?')) location.replace(location.pathname + pending);
  } catch {
    // nothing to resume
  }
}

export function ConnectPage({ route, email }: { route: Route; email: string }) {
  const p = route.params;
  const request = {
    client_id: p.get('client_id') ?? '',
    redirect_uri: p.get('redirect_uri') ?? '',
    code_challenge: p.get('code_challenge') ?? '',
    state: p.get('state') ?? '',
    scope: p.get('scope') ?? '',
  };
  const [client, setClient] = useState<MCPClientInfo | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    api.mcpClient(request.client_id, request.redirect_uri, request.scope).then(setClient, (err) => setError(errorMessage(err)));
  }, [request.client_id, request.redirect_uri, request.scope]);

  async function answer(allow: boolean) {
    setBusy(true);
    setError('');
    try {
      const { redirect_to } = await api.mcpAuthorize({ ...request, allow });
      location.replace(redirect_to);
    } catch (err) {
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <div className="card stack connect">
      {!client && !error && <p className="muted loading">{t('Loading…')}</p>}
      {client && (
        <>
          <h1>{t('Connect {app}', { app: client.client_name })}</h1>
          <p>
            {tx('{app} is asking to reach your routines, signed in as {email}. It will be able to:', {
              app: <strong>{client.client_name}</strong>,
              email: <strong>{email}</strong>,
            })}
          </p>
          <ul className="connect-list">
            <li>{t('see your routines and how the days went')}</li>
            {!client.read_only && <li>{t('tick items, set a routine aside, and change your routines')}</li>}
          </ul>
          <p className="muted hint-text">
            {client.read_only
              ? t("It's read-only: it can't change anything. You can disconnect it at any time in Settings → Claude.")
              : t("It can't see your password. You can disconnect it at any time in Settings → Claude.")}
          </p>
          <p className="muted hint-text">{tx("You'll go back to {host}.", { host: <strong>{client.redirect_host}</strong> })}</p>
          <div className="row end">
            <button type="button" className="secondary" disabled={busy} onClick={() => answer(false)}>
              {t('Deny')}
            </button>
            <button type="button" disabled={busy} onClick={() => answer(true)}>
              {t('Allow')}
            </button>
          </div>
        </>
      )}
      {error && (
        <>
          <p role="alert" className="error">
            {error}
          </p>
          <a href="#/">{t('Go to your routines')}</a>
        </>
      )}
    </div>
  );
}
