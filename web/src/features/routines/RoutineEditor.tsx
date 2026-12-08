// One routine on the Routines page: a row that says what it is (when, which
// days, how many items) and opens into its editor. Changes save as they're
// made; there's no Save button.
import { useEffect, useRef, useState, type CSSProperties, type FormEvent, type KeyboardEvent } from 'react';
import { api, type Item, type Routine } from '../../api';
import { Icon } from '../../components/Icon';
import { t, tn } from '../../i18n';
import { sky } from '../today/TodayPage';
import { addHour, reminderText } from './NewRoutine';
import { useReorder, type ReorderHandle } from './reorder';
import { daysSummary, everyDay, WeekdayPicker } from './weekdays';

/**
 * Enter saves a name (by leaving the field, which saves it); Escape puts
 * back the name it had and leaves.
 */
function useNameField(name: string, onSave: (name: string) => void) {
  const [value, setValue] = useState(name);
  const cancelled = useRef(false);
  useEffect(() => setValue(name), [name]);
  return {
    value,
    onChange: (e: { target: { value: string } }) => setValue(e.target.value),
    onKeyDown(e: KeyboardEvent<HTMLInputElement>) {
      if (e.nativeEvent.isComposing) return;
      if (e.key === 'Enter') {
        e.preventDefault();
        e.currentTarget.blur();
      } else if (e.key === 'Escape') {
        e.stopPropagation();
        cancelled.current = true;
        e.currentTarget.blur();
      }
    },
    onBlur() {
      const v = value.trim();
      if (!cancelled.current && v && v !== name) onSave(v);
      else setValue(name);
      cancelled.current = false;
    },
  };
}

export function RoutineEditor({
  routine,
  open,
  onToggle,
  run,
  onChange,
  onDelete,
  onRemoveItem,
  others,
  onMoveItem,
  justMade = false,
}: {
  routine: Routine;
  open: boolean;
  onToggle: () => void;
  run: (change: () => Promise<unknown>, reload?: boolean) => Promise<void>;
  onChange: (r: Routine) => void;
  onDelete: () => void;
  onRemoveItem: (item: Item, index: number) => void;
  /** The other routines, which an item can move to. */
  others: { id: number; name: string }[];
  onMoveItem: (item: Item, routineId: number) => void;
  justMade?: boolean;
}) {
  const [newItem, setNewItem] = useState('');
  const card = useRef<HTMLElement>(null);
  const weekdays = routine.weekdays ?? everyDay;
  useEffect(() => {
    if (justMade) card.current?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  }, [justMade]);

  function save(next: Routine) {
    onChange(next);
    run(() => api.updateRoutine(next.id, { name: next.name, starts_at: next.starts_at, nudge_at: next.nudge_at, weekdays: next.weekdays }));
  }
  const nameField = useNameField(routine.name, (n) => save({ ...routine, name: n }));

  async function add(e: FormEvent) {
    e.preventDefault();
    const n = newItem.trim();
    if (!n) return;
    setNewItem('');
    await run(async () => {
      const it = await api.addItem(routine.id, n);
      onChange({ ...routine, items: [...routine.items, it] });
    });
  }

  function move(from: number, to: number) {
    if (to < 0 || to >= routine.items.length || to === from) return;
    const items = [...routine.items];
    items.splice(to, 0, ...items.splice(from, 1));
    onChange({ ...routine, items });
    run(() => api.reorderItems(routine.id, items.map((i) => i.id)));
  }
  const reorder = useReorder<HTMLOListElement>(move);

  // Moved with the keyboard: its handle keeps the focus (the row's element moved).
  const keepFocus = useRef<number | null>(null);
  useEffect(() => {
    if (keepFocus.current === null) return;
    reorder.list.current?.querySelector<HTMLElement>(`[data-item="${keepFocus.current}"] .grip`)?.focus();
    keepFocus.current = null;
  }, [routine.items]);

  const meta = [
    t('From {time}', { time: routine.starts_at }),
    daysSummary(weekdays),
    tn(routine.items.length, '{n} item', '{n} items'),
  ].join(' · ');

  return (
    <article className={`card editor${open ? ' open' : ''}${justMade ? ' just-made' : ''}`} aria-label={routine.name} ref={card}>
      <button type="button" className="routine-summary" aria-expanded={open} onClick={onToggle}>
        <span className="swatch" data-sky={sky(routine.starts_at)} aria-hidden="true" />
        <span className="grow">
          <span className="routine-name block">{routine.name}</span>
          <span className="muted small block">{meta}</span>
        </span>
        <span className="chevron" aria-hidden="true">
          <Icon name="chevron" />
        </span>
      </button>
      {open && (
        <div className="stack editor-body">
          <label className="field">
            <span>{t('Routine name')}</span>
            <input {...nameField} maxLength={60} enterKeyHint="done" />
          </label>
          <div className="times">
            <label className="field">
              <span>{t('Shows from')}</span>
              <input
                type="time"
                value={routine.starts_at}
                required
                onChange={(e) => e.target.value && save({ ...routine, starts_at: e.target.value })}
              />
            </label>
            <div className="field">
              <span>{t('Reminder')}</span>
              <span className="row">
                <input
                  type="checkbox"
                  className="switch"
                  aria-label={t('Remind me')}
                  checked={routine.nudge_at !== null}
                  onChange={(e) => save({ ...routine, nudge_at: e.target.checked ? addHour(routine.starts_at) : null })}
                />
                {routine.nudge_at !== null && (
                  <input
                    type="time"
                    aria-label={t('Reminder time')}
                    value={routine.nudge_at}
                    onChange={(e) => e.target.value && save({ ...routine, nudge_at: e.target.value })}
                  />
                )}
              </span>
            </div>
          </div>
          <p className="hint muted">{routine.nudge_at ? reminderText(routine.nudge_at, routine.starts_at) : t('No reminder.')}</p>
          <div className="field">
            <span>{t('Days of the week')}</span>
            <WeekdayPicker value={weekdays} onChange={(days) => save({ ...routine, weekdays: days })} />
          </div>
          <ol className={`edit-items${reorder.dragging !== null ? ' reordering' : ''}`} ref={reorder.list}>
            {routine.items.map((it, i) => (
              <ItemRow
                key={it.id}
                id={it.id}
                name={it.name}
                handle={reorder.handle(i)}
                style={reorder.rowStyle(i)}
                dragging={reorder.dragging === i}
                onRename={(n) => {
                  onChange({ ...routine, items: routine.items.map((x) => (x.id === it.id ? { ...x, name: n } : x)) });
                  run(() => api.renameItem(it.id, n));
                }}
                onStep={(by) => {
                  keepFocus.current = it.id;
                  move(i, i + by);
                }}
                onRemove={() => onRemoveItem(it, i)}
                moveTo={others}
                onMove={(to) => onMoveItem(it, to)}
              />
            ))}
          </ol>
          <form className="row" onSubmit={add}>
            <input aria-label={t('New item')} placeholder={t('Add an item')} value={newItem} maxLength={60} onChange={(e) => setNewItem(e.target.value)} />
            <button type="submit" disabled={!newItem.trim()}>
              {t('Add')}
            </button>
          </form>
          <button type="button" className="link danger" onClick={onDelete}>
            {t('Delete routine')}
          </button>
        </div>
      )}
    </article>
  );
}

/**
 * An item in the editor: a handle to drag it (or move it with the arrow
 * keys), its name to edit in place, an arrow to move it to another routine
 * (the device's own list of them), and a cross to take it out.
 */
function ItemRow({
  id,
  name,
  handle,
  style,
  dragging,
  onRename,
  onStep,
  onRemove,
  moveTo,
  onMove,
}: {
  id: number;
  name: string;
  handle: ReorderHandle;
  style: CSSProperties | undefined;
  dragging: boolean;
  onRename: (name: string) => void;
  onStep: (by: -1 | 1) => void;
  onRemove: () => void;
  moveTo: { id: number; name: string }[];
  onMove: (routineId: number) => void;
}) {
  const field = useNameField(name, onRename);
  return (
    <li className={`row${dragging ? ' dragging' : ''}`} style={style} data-item={id}>
      <button
        type="button"
        className="icon-button grip"
        aria-label={t('Reorder {item}', { item: name })}
        title={t('Drag to reorder, or use the arrow keys')}
        {...handle}
        onKeyDown={(e) => {
          if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
            e.preventDefault();
            onStep(e.key === 'ArrowUp' ? -1 : 1);
          }
        }}
      >
        <Icon name="grip" />
      </button>
      <input className="grow plain" aria-label={t('Item name')} maxLength={60} enterKeyHint="done" {...field} />
      {moveTo.length > 0 && (
        <label className="move" title={t('Move {item} to', { item: name })}>
          <Icon name="move" />
          <select aria-label={t('Move {item} to', { item: name })} value="" onChange={(e) => e.target.value && onMove(Number(e.target.value))}>
            <option value="" disabled>
              {t('Move to…')}
            </option>
            {moveTo.map((r) => (
              <option key={r.id} value={r.id}>
                {r.name}
              </option>
            ))}
          </select>
        </label>
      )}
      <button type="button" className="icon-button" aria-label={t('Remove {item}', { item: name })} onClick={onRemove}>
        <Icon name="remove" />
      </button>
    </li>
  );
}
