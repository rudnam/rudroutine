// Claude: connections that let an MCP client (the Claude app, Claude
// Desktop, Claude Code) reach your routines, to see how they're going and
// tick items. As in RudWallet's Settings → Claude.
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { api, cached, errorMessage, type MCPToken } from '../../api';
import { t } from '../../i18n';
import { locale } from '../../language';

/** Where MCP clients connect: this site. */
const mcpURL = `${location.origin}/mcp`;

/** An address or token shown in full, with a button that copies it. */
function CopyField({ value, label, testId }: { value: string; label: string; testId: string }) {
  const [copied, setCopied] = useState(false);
  const code = useRef<HTMLElement>(null);
  // The label rolls in once it has changed, not when the page first draws it.
  const changed = useRef(false);
  if (copied) changed.current = true;

  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => setCopied(false), 2000);
    return () => clearTimeout(timer);
  }, [copied]);

  async function copy() {
    try {
      await navigator.clipboard.writeText(value);
      setCopied(true);
      return;
    } catch {
      // No Clipboard API: the page isn't HTTPS (a server on the LAN), or
      // permission was refused. Fall back to selecting it and copying the
      // selection; if even that fails, it stays selected to copy by hand.
    }
    if (!code.current) return;
    getSelection()?.selectAllChildren(code.current);
    if (document.execCommand('copy')) setCopied(true);
  }

  return (
    <div className="row copy-field">
      <code ref={code} className="address grow" data-testid={testId}>
        {value}
      </code>
      <button type="button" className="secondary" onClick={copy} aria-label={copied ? t('Copied') : label}>
        <span key={String(copied)} className={changed.current ? 'swap' : undefined}>
          {copied ? t('Copied') : t('Copy')}
        </span>
      </button>
    </div>
  );
}

const date = (iso: string) => new Date(iso).toLocaleDateString(locale(), { day: 'numeric', month: 'short' });

export function ClaudeSettings({ demo }: { demo?: boolean }) {
  const [tokens, setTokens] = useState<MCPToken[] | null>(cached.mcpTokens);
  const [fresh, setFresh] = useState<MCPToken | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    if (!demo) api.mcpTokens().then(setTokens, (err) => setError(errorMessage(err)));
  }, [demo]);

  async function create(e: FormEvent) {
    e.preventDefault();
    setError('');
    try {
      setFresh(await api.createMCPToken('Claude'));
      setTokens(await api.mcpTokens());
    } catch (err) {
      setError(errorMessage(err));
    }
  }

  async function remove(tok: MCPToken) {
    if (!confirm(t('Disconnect "{name}"? It can no longer reach your routines.', { name: tok.name }))) return;
    try {
      await api.deleteMCPToken(tok.id);
      if (fresh?.id === tok.id) setFresh(null);
      setTokens(await api.mcpTokens());
    } catch (err) {
      setError(errorMessage(err));
    }
  }

  return (
    <article className="card stack" aria-label="Claude">
      <h2>Claude</h2>
      <p className="hint-text">{t('Ask Claude how your mornings went, or tell it what you did.')}</p>
      {demo ? (
        <p className="muted hint-text">{t('Claude needs an account of your own; it isn’t available in the demo.')}</p>
      ) : (
        <>
          <p className="hint-text">{t('In the Claude app: Settings › Connectors › Add custom connector, paste this address, then allow it here.')}</p>
          <CopyField value={mcpURL} label={t('Copy address')} testId="mcp-url" />
          {fresh?.token && (
            <div className="notice stack" role="status">
              <strong>{t("Copy this token now. It won't be shown again.")}</strong>
              <CopyField value={fresh.token} label={t('Copy token')} testId="mcp-token" />
              <span className="muted hint-text">
                Claude Code: <code>claude mcp add --transport http routine {mcpURL} --header "Authorization: Bearer …"</code>
              </span>
            </div>
          )}
          <form onSubmit={create}>
            <button type="submit" className="secondary">
              {t('Make a token instead')}
            </button>
          </form>
          {tokens && tokens.length > 0 && (
            <ul className="connections" aria-label={t('Connections')}>
              {tokens.map((tok) => (
                <li key={tok.id} className="row">
                  <span className="grow">
                    <span className="block">{tok.name}</span>
                    <span className="muted hint-text">
                      {t('Since {day}', { day: date(tok.created_at) })}
                      {' · '}
                      {tok.last_used_at ? t('last used {day}', { day: date(tok.last_used_at) }) : t('not used yet')}
                      {tok.read_only && <> · {t('read-only')}</>}
                    </span>
                  </span>
                  <button type="button" className="link danger" onClick={() => remove(tok)}>
                    {t('Disconnect')}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </>
      )}
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
    </article>
  );
}
