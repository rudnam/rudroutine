// Settings: how the app looks and speaks, when a day starts, Claude, and
// the account. Each change saves as it's made.
import { useEffect, useState, type FormEvent } from 'react';
import { api, cached, errorMessage, type Me, type Settings } from '../../api';
import { LanguagePicker } from '../../components/LanguagePicker';
import { t } from '../../i18n';
import { setTheme, theme, type Theme } from '../../theme';
import { ClaudeSettings } from '../claude/ClaudeSettings';

export function SettingsPage({ me, onDeleted }: { me: Me; onDeleted: () => void }) {
  return (
    <section className="stack">
      <h1>{t('Settings')}</h1>
      <Appearance />
      <DaySettings />
      <ClaudeSettings demo={me.demo} />
      {!me.demo && <AccountSettings me={me} onDeleted={onDeleted} />}
    </section>
  );
}

/** Light, dark, or the device's, and the language: kept in this browser. */
function Appearance() {
  const [picked, setPicked] = useState<Theme>(theme);
  const choices: { value: Theme; label: string }[] = [
    { value: 'auto', label: t('Auto') },
    { value: 'light', label: t('Light') },
    { value: 'dark', label: t('Dark') },
  ];
  return (
    <article className="card stack" aria-label={t('Appearance')}>
      <h2>{t('Appearance')}</h2>
      <div className="segmented" role="radiogroup" aria-label={t('Theme')}>
        {choices.map((c) => (
          <label key={c.value} className={picked === c.value ? 'on' : undefined}>
            <input
              type="radio"
              name="theme"
              value={c.value}
              checked={picked === c.value}
              onChange={() => {
                setTheme(c.value);
                setPicked(c.value);
              }}
            />
            {c.label}
          </label>
        ))}
      </div>
      <p className="hint muted">{t('Auto follows your device. Kept in this browser.')}</p>
      <div className="row">
        <span className="grow">{t('Language')}</span>
        <LanguagePicker />
      </div>
    </article>
  );
}

/**
 * The account, and deleting it with everything in it (confirmed with the
 * password, or the email for an account that signs in with Google). The
 * privacy policy (and the Play Store listing) point here.
 */
function AccountSettings({ me, onDeleted }: { me: Me; onDeleted: () => void }) {
  const [open, setOpen] = useState(false);
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function remove(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      await api.deleteAccount(me.has_password ? { password: confirm } : { email: confirm });
      onDeleted();
    } catch (err) {
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <article className="card stack" aria-label={t('Account')} id="account">
      <h2>{t('Account')}</h2>
      <p className="hint-text">{me.email}</p>
      {!open ? (
        <button type="button" className="link danger" onClick={() => setOpen(true)}>
          {t('Delete account')}
        </button>
      ) : (
        <form className="stack" onSubmit={remove}>
          <p className="hint-text">{t('This deletes your account and everything in it: routines, history and connections. It can’t be undone.')}</p>
          <label className="field">
            <span>{me.has_password ? t('Password') : t('Type your email to confirm')}</span>
            <input
              type={me.has_password ? 'password' : 'email'}
              autoComplete={me.has_password ? 'current-password' : 'off'}
              value={confirm}
              onChange={(e) => setConfirm(e.target.value)}
            />
          </label>
          {error && (
            <p role="alert" className="error">
              {error}
            </p>
          )}
          <div className="row">
            <button type="submit" className="danger-fill" disabled={busy || !confirm}>
              {t('Delete account')}
            </button>
            <button type="button" className="secondary" onClick={() => setOpen(false)}>
              {t('Cancel')}
            </button>
          </div>
        </form>
      )}
    </article>
  );
}

/** When a day starts, and in which time zone. */
function DaySettings() {
  const [settings, setSettings] = useState<Settings | null>(cached.settings);
  const [error, setError] = useState('');
  useEffect(() => {
    api.settings().then(setSettings, (err) => setError(errorMessage(err)));
  }, []);
  if (!settings) return error ? <p className="error">{error}</p> : null;

  async function save(next: Settings) {
    setSettings(next);
    setError('');
    try {
      setSettings(await api.updateSettings(next));
    } catch (err) {
      setError(errorMessage(err));
    }
  }
  const device = Intl.DateTimeFormat().resolvedOptions().timeZone;
  return (
    <article className="card stack" aria-label={t('Days')}>
      <h2>{t('Days')}</h2>
      <label className="field">
        <span>{t('A new day starts at')}</span>
        <input
          type="time"
          max="12:00"
          value={settings.day_starts_at}
          onChange={(e) => e.target.value && save({ ...settings, day_starts_at: e.target.value })}
        />
      </label>
      <p className="hint muted">{t('Until then, ticks still count for the day before.')}</p>
      <p className="row">
        <span className="grow">
          {t('Time zone')}: <strong>{settings.time_zone}</strong>
        </span>
        {settings.time_zone !== device && (
          <button type="button" className="link" onClick={() => save({ ...settings, time_zone: device })}>
            {t('Use {zone}', { zone: device })}
          </button>
        )}
      </p>
      {error && <p className="error">{error}</p>}
    </article>
  );
}
