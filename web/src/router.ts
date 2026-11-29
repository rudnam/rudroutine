// A tiny hash router: #/records?category=3. Hash routes need no server
// support and survive reloads.
import { useEffect, useState } from 'react';
import { flushSync } from 'react-dom';

export interface Route {
  page: string;
  params: URLSearchParams;
}

function parse(): Route {
  const [path, qs = ''] = location.hash.replace(/^#\/?/, '').split('?');
  return { page: path || 'home', params: new URLSearchParams(qs) };
}

/** The tabs, left to right: going to one further right slides the page left. */
const tabOrder = ['home', 'history', 'routines', 'settings'];
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

/** Which way a move between two pages goes, for the slide: see styles.css. */
function direction(from: string, to: string): 'forward' | 'back' | 'none' {
  const a = tabOrder.indexOf(from);
  const b = tabOrder.indexOf(to);
  if (a < 0 || b < 0 || a === b) return 'none';
  return b > a ? 'forward' : 'back';
}

export function useRoute(): Route {
  const [route, setRoute] = useState(parse);
  useEffect(() => {
    let current = parse().page;
    const show = () => {
      const next = parse();
      current = next.page;
      flushSync(() => setRoute(next));
      window.scrollTo(0, 0);
    };
    // The browser snapshots the old page, React draws the new one, and the
    // two slide past each other (a view transition). Without support, or with
    // reduced motion, the page just changes.
    const on = () => {
      const to = parse().page;
      if (!document.startViewTransition || reducedMotion.matches || to === current) {
        show();
        return;
      }
      const root = document.documentElement;
      root.dataset.nav = direction(current, to);
      const tr = document.startViewTransition(show);
      // Skipped when another move starts first: the page still changes.
      tr.ready.catch(() => {});
      const done = () => {
        if (document.activeViewTransition == null) delete root.dataset.nav;
      };
      tr.finished.then(done, done);
    };
    window.addEventListener('hashchange', on);
    return () => window.removeEventListener('hashchange', on);
  }, []);
  return route;
}

export function href(page: string, params?: Record<string, string | number>): string {
  const qs = params ? new URLSearchParams(Object.entries(params).map(([k, v]) => [k, String(v)])).toString() : '';
  return `#/${page}${qs ? `?${qs}` : ''}`;
}

export function navigate(page: string, params?: Record<string, string | number>) {
  location.hash = href(page, params);
}

/** navigate, replacing the current history entry, e.g. to drop a used link's token. */
export function replaceRoute(page: string, params?: Record<string, string | number>) {
  history.replaceState(null, '', href(page, params));
  window.dispatchEvent(new HashChangeEvent('hashchange'));
}
