// The introduction page at /. Links meant for the app (/#/...) and the app
// installed to a home screen are sent on to /app/.
import './styles.css';
import './landing.css';
import { language, setLanguage } from './language';

const forApp = location.hash.startsWith('#/') || matchMedia('(display-mode: standalone)').matches;
if (forApp) location.replace('/app/' + location.search + location.hash);
else {
  translate();
  document.querySelector('#language-toggle')?.addEventListener('click', () => {
    setLanguage(language() === 'ja' ? 'en' : 'ja');
    translate();
  });
  revealOnScroll();
  offerDemo();
  tryRoutine();
}

// The routine in the hero works like the app's: each tick fills the meter,
// and the last one says it's done and raises the sun. Nothing is saved.
function tryRoutine() {
  const card = document.querySelector<HTMLElement>('#try-routine');
  if (!card) return;
  const labels = [...card.querySelectorAll<HTMLLabelElement>('label.item')];
  const bars = card.querySelectorAll('.meter i');
  const count = card.querySelector('.count')!;
  const n = card.querySelector<HTMLElement>('.count .n')!;
  const finished = card.querySelector<HTMLElement>('.finished')!;
  const show = (just?: HTMLLabelElement) => {
    const done = labels.filter((l) => l.querySelector('input')!.checked).length;
    const all = done === labels.length;
    labels.forEach((l) => {
      l.classList.toggle('done', l.querySelector('input')!.checked);
      l.classList.toggle('just', l === just && l.classList.contains('done'));
    });
    bars.forEach((b, i) => b.classList.toggle('on', i < done));
    if (n.textContent !== String(done)) {
      n.textContent = String(done);
      n.classList.remove('roll');
      void n.offsetWidth; // restarts the roll
      if (just) n.classList.add('roll');
    }
    count.classList.toggle('all', all);
    // Its room is kept while it's hidden, so the widget doesn't grow when it shows.
    if (all && !finished.classList.contains('shown')) finished.textContent = finished.textContent; // announced afresh
    finished.classList.toggle('shown', all);
    card.classList.toggle('all-done', all);
    card.classList.toggle('celebrate', all);
  };
  labels.forEach((l) => l.querySelector('input')!.addEventListener('change', () => show(l)));
  show();
}

// "Try the demo" shows only when the server offers demos (DEMO).
function offerDemo() {
  fetch('/api/auth/options')
    .then((r) => (r.ok ? r.json() : null))
    .then((o: { demo?: boolean } | null) => {
      if (o?.demo) document.querySelectorAll<HTMLElement>('[data-demo-hidden]').forEach((el) => (el.hidden = false));
    })
    .catch(() => {}); // without it, the page simply has no demo button
}

// The page is written in English; each text's Japanese is in its data-ja
// (HTML, ours). The English is kept in data-en to switch back.
function translate() {
  const ja = language() === 'ja';
  document.querySelectorAll<HTMLElement>('[data-ja]').forEach((el) => {
    el.dataset.en ??= el.innerHTML;
    el.innerHTML = ja ? el.dataset.ja! : el.dataset.en;
  });
  const description = document.querySelector<HTMLMetaElement>('meta[data-ja-content]');
  if (description) {
    description.dataset.en ??= description.content;
    description.content = ja ? description.dataset.jaContent! : description.dataset.en;
  }
  // The switch names the other language, in that language.
  const toggle = document.querySelector<HTMLElement>('#language-toggle');
  if (toggle) toggle.lang = ja ? 'en' : 'ja';
}

// Sections fade up as they come into view, once each. With reduced motion
// (or no IntersectionObserver) nothing is hidden in the first place.
function revealOnScroll() {
  if (matchMedia('(prefers-reduced-motion: reduce)').matches || !('IntersectionObserver' in window)) return;
  document.documentElement.classList.add('motion');
  const seen = new IntersectionObserver(
    (entries) => {
      for (const e of entries) {
        if (!e.isIntersecting) continue;
        e.target.classList.add('in');
        seen.unobserve(e.target);
      }
    },
    { rootMargin: '0px 0px -12% 0px' },
  );
  document.querySelectorAll('.reveal').forEach((el) => seen.observe(el));
}
