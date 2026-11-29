// Light, dark, or the device's (auto): picked under Settings › Appearance
// and kept in this browser, as the language is, so / and /app/ share it.
// styles.css reads <html data-theme>; without it, it follows the device.

export type Theme = 'auto' | 'light' | 'dark';

const storageKey = 'rudroutine:theme';
const dark = matchMedia('(prefers-color-scheme: dark)');

function saved(): Theme {
  try {
    const v = localStorage.getItem(storageKey);
    return v === 'light' || v === 'dark' ? v : 'auto';
  } catch {
    return 'auto'; // storage blocked: follow the device
  }
}

let current: Theme = saved();
apply();
// On auto, the browser's bar follows the device as it changes.
dark.addEventListener('change', apply);

/** The theme picked here; 'auto' follows the device. */
export function theme(): Theme {
  return current;
}

export function setTheme(next: Theme) {
  try {
    if (next === 'auto') localStorage.removeItem(storageKey);
    else localStorage.setItem(storageKey, next);
  } catch {
    // Not kept, but used until the page is closed.
  }
  current = next;
  apply();
}

function apply() {
  const root = document.documentElement;
  if (current === 'auto') delete root.dataset.theme;
  else root.dataset.theme = current;
  // The phone's status bar matches the page behind it (--bg in styles.css).
  const isDark = current === 'dark' || (current === 'auto' && dark.matches);
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', isDark ? '#1c1512' : '#f5f0ea');
}
