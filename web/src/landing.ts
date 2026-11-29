// The introduction page at /. Links meant for the app (/#/...) and the app
// installed to a home screen are sent on to /app/.
import './styles.css';
import './landing.css';
import './theme';
import { language, setLanguage } from './language';

// The hero's widget and the five pictures below show one phone's routines.
// The time switch picks the routine whose time it is (as on a phone, every
// widget moves on to it, in its sky); ticking in any widget ticks it in all.
// Done shows as every item ticked, the count full and the sun up; the
// next-item widgets say "Morning done." in place of the next item.
// The hero is the one for screen readers and the keyboard: the pictures are
// hidden from them. Nothing is saved.
type Sky = 'dawn' | 'day' | 'dusk' | 'night';
type Item = { en: string; ja: string; done: boolean };
/** start: minutes since 04:00, when a day starts in the app. */
type Routine = { start: number; from: string; en: string; ja: string; items: Item[] };
const item = (en: string, ja: string, done = false): Item => ({ en, ja, done });
const routines: Record<Sky, Routine> = {
  dawn: { start: 120, from: '06:00', en: 'Morning', ja: '朝', items: [
    item('Make the bed', 'ベッドを整える', true), item('Drink a glass of water', '水を一杯飲む', true),
    item('Stretch', 'ストレッチ'), item('Brush teeth', '歯みがき'), item('Wash face', '顔を洗う')] },
  day: { start: 510, from: '12:30', en: 'Lunch break', ja: '昼休み', items: [
    item('Step outside', '外に出る', true), item('Drink some water', '水を飲む'), item('Stretch your back', '背中を伸ばす')] },
  dusk: { start: 840, from: '18:00', en: 'Workout', ja: '運動', items: [
    item('Change clothes', '着替える', true), item('Warm up', 'ウォームアップ'), item('Run for 30 minutes', '30分走る'), item('Cool down', 'クールダウン')] },
  night: { start: 960, from: '20:00', en: 'Evening', ja: '夜', items: [
    item('Tidy up', '片付ける', true), item('Get tomorrow ready', '明日の準備'), item('Brush teeth', '歯みがき'), item('Put the phone away', 'スマホを置く')] },
};
let sky: Sky = 'dawn';
const ja = () => language() === 'ja';
const all = (selector: string) => [...document.querySelectorAll<HTMLElement>(selector)];
const TICK = '<span class="tick" aria-hidden="true"><svg viewBox="0 0 24 24"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg></span>';

/** Sets a text in both languages (translate() switches it later) and shows the one in use. */
function text(el: HTMLElement, en: string, japanese: string) {
  el.dataset.en = en;
  el.dataset.ja = japanese;
  el.innerHTML = ja() ? japanese : en;
}

/** Draws the routine whose time it is into every widget: its sky, name, time and items. */
function drawRoutine() {
  const r = routines[sky];
  all('[data-r-sky]').forEach((el) => (el.dataset.sky = sky));
  all('[data-r-name]').forEach((el) => text(el, r.en, r.ja));
  all('[data-r-from]').forEach((el) => text(el, `From ${r.from}`, `${r.from}から`));
  all('[data-r-total]').forEach((el) => (el.textContent = String(r.items.length)));
  all('.meter').forEach((m) => (m.innerHTML = '<i></i>'.repeat(r.items.length)));
  for (const list of all('[data-r-items]')) {
    const hidden = !!list.closest('[aria-hidden]'); // a picture: out of the Tab order
    // Every item, as on Android: the list fills its widget and scrolls.
    list.innerHTML = r.items
      .map((it, i) =>
        `<li><label class="item"><input type="checkbox" data-item="${i}"${hidden ? ' tabindex="-1"' : ''}>${TICK}` +
        `<span class="grow" data-en="${it.en}" data-ja="${it.ja}">${ja() ? it.ja : it.en}</span></label></li>`,
      )
      .join('');
  }
  syncRoutine();
}

/** Shows what's ticked, in every widget: the ticks, counts, meters, next item and "done". */
function syncRoutine(just?: number) {
  const r = routines[sky];
  const count = r.items.filter((it) => it.done).length;
  const finished = count === r.items.length;
  const next = r.items.find((it) => !it.done);
  for (const box of document.querySelectorAll<HTMLInputElement>('input[data-item]')) {
    const i = Number(box.dataset.item);
    box.checked = r.items[i].done;
    const label = box.closest('label')!;
    label.classList.toggle('done', box.checked);
    label.classList.toggle('just', i === just && box.checked);
    // A list scrolls to the item just ticked or unticked, so it doesn't change out of sight.
    const list = label.closest<HTMLElement>('[data-r-items]');
    if (i === just && list) {
      const row = label.parentElement!;
      if (row.offsetTop < list.scrollTop) list.scrollTop = row.offsetTop;
      else if (row.offsetTop + row.offsetHeight > list.scrollTop + list.clientHeight) list.scrollTop = row.offsetTop + row.offsetHeight - list.clientHeight;
    }
  }
  all('.meter').forEach((m) => [...m.children].forEach((bar, i) => bar.classList.toggle('on', i < count)));
  for (const el of all('[data-done-count]')) {
    if (el.textContent === String(count)) continue;
    el.textContent = String(count);
    if (just === undefined || !el.classList.contains('n')) continue;
    el.classList.remove('roll');
    void el.offsetWidth; // restarts the roll
    el.classList.add('roll');
  }
  const doneText = ja() ? `${r.ja}のルーティン完了。` : `${r.en} done.`;
  // Screen readers hear it when it's done (a live region, empty until then).
  document.querySelector('#try-done')!.textContent = finished ? doneText : '';
  // The sun (or moon) rises once it's done; the hero's "done" rises into place when it happens.
  all('[data-r-sky].sky').forEach((el) => el.classList.toggle('all-done', finished));
  const nextName = finished ? doneText : ja() ? next!.ja : next!.en;
  // The next item was just ticked (from any widget): the next-item widgets show it.
  const moved = just !== undefined && r.items[just].done && shownNext === (ja() ? r.items[just].ja : r.items[just].en);
  showNext(nextName, moved);
  for (const button of document.querySelectorAll<HTMLButtonElement>('[data-next-button]')) {
    button.classList.toggle('done', finished);
    button.disabled = finished;
  }
}

let shownNext = '';
let swap = 0;
/**
 * Puts [name] in the next-item widgets. When the one they showed was just ticked
 * ([ticked]), its tick fills in first, then the next item rolls up into its place.
 */
function showNext(name: string, ticked: boolean) {
  clearTimeout(swap);
  shownNext = name;
  const buttons = all('[data-next-button]');
  const put = (roll: boolean) => {
    buttons.forEach((b) => b.classList.remove('ticked'));
    for (const el of all('[data-next-name]')) {
      el.textContent = name;
      el.classList.remove('roll');
      if (!roll) continue;
      void el.offsetWidth; // restarts the roll
      el.classList.add('roll');
    }
  };
  if (!ticked || matchMedia('(prefers-reduced-motion: reduce)').matches) return put(false);
  buttons.forEach((b) => b.classList.add('ticked'));
  swap = setTimeout(() => put(true), 200);
}

/** The routine whose time it is at [minute] (since 04:00): the last to have started, or else the first. */
function routineAt(minute: number): Sky {
  let at: Sky = 'dawn';
  for (const key of Object.keys(routines) as Sky[]) if (routines[key].start <= minute) at = key;
  return at;
}

/** Now, as minutes since 04:00 on the visitor's clock, to the five minutes. */
function now(): number {
  const d = new Date();
  return Math.floor(((d.getHours() * 60 + d.getMinutes() - 240 + 1440) % 1440) / 5) * 5;
}

/** Sets the phone's time: its clock, and the routine whose time it is if that changed. */
function setTime(minute: number) {
  const clock = (minute + 240) % 1440;
  const shown = `${Math.floor(clock / 60)}:${String(clock % 60).padStart(2, '0')}`;
  all('[data-r-clock]').forEach((el) => (el.textContent = shown));
  const slider = document.querySelector<HTMLInputElement>('#phone-time');
  if (slider) {
    slider.value = String(minute);
    slider.setAttribute('aria-valuetext', shown);
  }
  all('[data-now]').forEach((el) => (el.hidden = minute === now()));
  const at = routineAt(minute);
  if (at !== sky) {
    sky = at;
    drawRoutine();
  }
}

function tryRoutine() {
  if (!document.querySelector('#try-routine')) return;
  document.addEventListener('change', (e) => {
    const target = e.target as HTMLInputElement;
    if (!target.matches('input[data-item]')) return;
    const i = Number(target.dataset.item);
    routines[sky].items[i].done = target.checked;
    syncRoutine(i);
  });
  document.querySelector('#phone-time')?.addEventListener('input', (e) => setTime(Number((e.target as HTMLInputElement).value)));
  document.addEventListener('click', (e) => {
    const target = e.target as Element;
    if (target.closest('[data-now]')) return setTime(now());
    if (!target.closest('[data-next-button]')) return;
    const i = routines[sky].items.findIndex((it) => !it.done);
    if (i < 0) return;
    routines[sky].items[i].done = true;
    syncRoutine(i);
  });
  drawRoutine();
  setTime(now());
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

// Last, so everything above is defined when it runs.
const forApp = location.hash.startsWith('#/') || matchMedia('(display-mode: standalone)').matches;
if (forApp) location.replace('/app/' + location.search + location.hash);
else {
  translate();
  document.querySelector('#language-toggle')?.addEventListener('click', () => {
    setLanguage(language() === 'ja' ? 'en' : 'ja');
    translate();
    syncRoutine();
  });
  revealOnScroll();
  offerDemo();
  tryRoutine();
}
