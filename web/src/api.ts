// Typed client for the Go API. Shapes mirror the Go handlers' JSON.
import { serverText } from './i18n';
import { language } from './language';

export interface Me {
  email: string;
  /** False for accounts that only sign in with Google. */
  has_password: boolean;
  /** The server emailed a link to confirm the address, and it hasn't been opened yet. */
  confirm_email: boolean;
  /** A throwaway demo account full of sample data, deleted within a day. */
  demo?: boolean;
}

/** The ways this server offers to sign in. */
export interface AuthOptions {
  google: boolean;
  /** Visitors can try a demo without an account. */
  demo?: boolean;
  /** A forgotten password can be reset by email. */
  reset?: boolean;
}

export interface Item {
  id: number;
  name: string;
}

export interface Routine {
  id: number;
  name: string;
  /** HH:MM: from then on, it's the routine the app opens to. */
  starts_at: string;
  /** HH:MM: the phone's one reminder if it isn't done by then; null for none. */
  nudge_at: string | null;
  /** The days of the week it's on: 1 (Monday) to 7 (Sunday). */
  weekdays: number[];
  items: Item[];
}

export interface DayRoutine extends Omit<Routine, 'items'> {
  /** "Not today": set aside for this day. */
  off: boolean;
  items: (Item & { done: boolean })[];
}

export interface Today {
  /** YYYY-MM-DD. A day starts at the settings' day_starts_at, not midnight. */
  day: string;
  /** The user's clock, HH:MM. */
  now: string;
  /** The routine whose time it is; 0 if there are none. */
  current_routine_id: number;
  routines: DayRoutine[];
  /** The user's settings, HH:MM and an IANA zone, for telling when the day moves on. */
  day_starts_at: string;
  time_zone: string;
}

/** A day of a habit: done, expected and not done, today and not done yet, or nothing expected. */
export type HabitDay = 'done' | 'missed' | 'today' | '';

/** History by habit (GET /api/habits): each item, followed across the routines it moved between. */
export interface Habits {
  from: string;
  to: string;
  /** The current routines in the day's order, each with its current habits. */
  routines: {
    id: number;
    name: string;
    habits: {
      /** The item it is now. */
      id: number;
      name: string;
      /** One per day from `from` to `to`. */
      days: HabitDay[];
      /** Done on `done` of `of` days (today counts once it's done). */
      done: number;
      of: number;
    }[];
  }[];
  /** Habits taken out (or whose routine was deleted) in the last year, the latest first. */
  past: { id: number; name: string; routine: string; from: string; to: string; days: number }[];
}

/** One habit's every day, from its first to today (GET /api/habits/{id}), and its moves between routines. */
export interface HabitHistory {
  id: number;
  name: string;
  routine: string;
  from: string;
  to: string;
  days: HabitDay[];
  moves: { day: string; from: string; to: string }[];
}

export interface Settings {
  time_zone: string;
  /** HH:MM, 00:00 to 12:00. */
  day_starts_at: string;
}

/** A connection for an MCP client such as Claude. */
export interface MCPToken {
  id: number;
  name: string;
  created_at: string;
  last_used_at: string | null;
  /** The token itself, only in the answer that created it. */
  token?: string;
  /** Made by signing in from the client, rather than a token made here. */
  signed_in?: boolean;
  /** Can look but not change anything. */
  read_only?: boolean;
}

/** An MCP client asking to connect, for the Connect page. */
export interface MCPClientInfo {
  client_name: string;
  /** Where the browser goes back to after the user answers. */
  redirect_host: string;
  /** The client asked to look only (scope=read). */
  read_only?: boolean;
}

export interface RoutineInput {
  name: string;
  starts_at: string;
  nudge_at: string | null;
  /** Left out: every day for a new routine, unchanged for an existing one. */
  weekdays?: number[];
}

/** A new routine can come with its first items, in order. */
export interface NewRoutineInput extends RoutineInput {
  items?: string[];
}

/** An error response from the API; message is safe to show the user. */
export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message);
  }
}

/**
 * The last answer to each GET, so a page opened again draws at once from it
 * and then refreshes, instead of showing "Loading…". Kept in memory only.
 */
const answers = new Map<string, unknown>();
/** GETs on their way, so a prefetch and a page asking together share one. */
const inFlight = new Map<string, Promise<unknown>>();
/** Answers that change who is signed in: nothing cached may outlive them. */
const signInPaths = new Set(['/api/signup', '/api/login', '/api/logout', '/api/demo', '/api/me', '/api/password/reset']);
let refreshTimer: ReturnType<typeof setTimeout> | undefined;

/** After a change, brings every cached answer up to date in the background. */
function refreshCache() {
  clearTimeout(refreshTimer);
  refreshTimer = setTimeout(() => {
    for (const path of answers.keys()) get(path).catch(() => answers.delete(path));
  }, 300);
}

function get<T>(path: string): Promise<T> {
  let p = inFlight.get(path) as Promise<T> | undefined;
  if (!p) {
    p = send<T>('GET', path)
      .then((data) => {
        answers.set(path, data);
        return data;
      })
      .finally(() => inFlight.delete(path));
    inFlight.set(path, p);
  }
  return p;
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  if (method === 'GET') return get<T>(path);
  if (signInPaths.has(path)) {
    answers.clear();
    clearTimeout(refreshTimer);
  }
  const data = await send<T>(method, path, body);
  if (!signInPaths.has(path)) refreshCache();
  return data;
}

async function send<T>(method: string, path: string, body?: unknown): Promise<T> {
  const res = await fetch(path, {
    method,
    // The server words emails (and anything else it writes) in the language
    // the app shows.
    headers: {
      'Accept-Language': language(),
      // A new user's days follow this device's time zone.
      'X-Time-Zone': Intl.DateTimeFormat().resolvedOptions().timeZone,
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
    // A change sent as the page goes away (a removal whose "Undo" ran out as
    // the tab closed, a tick just before) still reaches the server.
    keepalive: true,
  });
  if (res.status === 204) return undefined as T;
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new ApiError(data?.error ?? res.statusText, res.status);
  return data as T;
}

const paths = {
  today: (day?: string) => (day ? `/api/today?day=${day}` : '/api/today'),
  habits: (days = 30) => `/api/habits?days=${days}`,
  habit: (id: number) => `/api/habits/${id}`,
  routines: () => '/api/routines',
  settings: () => '/api/settings',
  mcpTokens: () => '/api/mcp/tokens',
};

/** The last answer the server gave, if any, to draw before the fresh one arrives. */
export const cached = {
  today: (day?: string) => (answers.get(paths.today(day)) as Today | undefined) ?? null,
  habits: (days?: number) => (answers.get(paths.habits(days)) as Habits | undefined) ?? null,
  habit: (id: number) => (answers.get(paths.habit(id)) as HabitHistory | undefined) ?? null,
  routines: () => (answers.get(paths.routines()) as Routine[] | undefined) ?? null,
  settings: () => (answers.get(paths.settings()) as Settings | undefined) ?? null,
  mcpTokens: () => (answers.get(paths.mcpTokens()) as MCPToken[] | undefined) ?? null,
};

export const api = {
  me: () => request<Me>('GET', '/api/me'),
  signUp: (email: string, password: string) => request<Me>('POST', '/api/signup', { email, password }),
  signIn: (email: string, password: string) => request<Me>('POST', '/api/login', { email, password }),
  signOut: () => request<void>('POST', '/api/logout'),
  authOptions: () => request<AuthOptions>('GET', '/api/auth/options'),
  /** Signs in to a new demo account with sample data, in the app's language and this time zone. */
  startDemo: () => request<Me>('POST', '/api/demo', { tz: Intl.DateTimeFormat().resolvedOptions().timeZone }),
  resendConfirmation: () => request<void>('POST', '/api/verify-email'),
  /** Deletes the account and all its data; confirmed with the password, or the email without one. */
  deleteAccount: (confirm: { password: string } | { email: string }) => request<void>('DELETE', '/api/me', confirm),
  /** Emails a link to choose a new password, if an account uses this address. */
  forgotPassword: (email: string) => request<void>('POST', '/api/password/forgot', { email }),
  /** Sets a new password with the emailed link's token, and signs in. */
  resetPassword: (token: string, password: string) => request<Me>('POST', '/api/password/reset', { token, password }),

  /** A day's routines: today, or a day up to 30 days back. */
  today: (day?: string) => request<Today>('GET', paths.today(day)),
  check: (itemId: number, day: string, done: boolean) =>
    request<void>('PUT', '/api/checks', { item_id: itemId, day, done }),
  setOff: (routineId: number, day: string, off: boolean) =>
    request<void>('PUT', '/api/days-off', { routine_id: routineId, day, off }),
  habits: (days = 30) => request<Habits>('GET', paths.habits(days)),
  habit: (id: number) => request<HabitHistory>('GET', paths.habit(id)),

  routines: () => request<Routine[]>('GET', paths.routines()),
  createRoutine: (r: NewRoutineInput) => request<Routine>('POST', '/api/routines', r),
  updateRoutine: (id: number, r: RoutineInput) => request<void>('PUT', `/api/routines/${id}`, r),
  deleteRoutine: (id: number) => request<void>('DELETE', `/api/routines/${id}`),
  addItem: (routineId: number, name: string) => request<Item>('POST', `/api/routines/${routineId}/items`, { name }),
  reorderItems: (routineId: number, itemIds: number[]) =>
    request<void>('PUT', `/api/routines/${routineId}/order`, { item_ids: itemIds }),
  renameItem: (id: number, name: string) => request<void>('PUT', `/api/items/${id}`, { name }),
  removeItem: (id: number) => request<void>('DELETE', `/api/items/${id}`),
  /** Moves an item to the end of another routine; History keeps it as one habit. Answers with the item there. */
  moveItem: (id: number, routineId: number) => request<Item>('POST', `/api/items/${id}/move`, { routine_id: routineId }),

  settings: () => request<Settings>('GET', paths.settings()),
  updateSettings: (s: Settings) => request<Settings>('PUT', '/api/settings', s),

  mcpTokens: () => request<MCPToken[]>('GET', paths.mcpTokens()),
  createMCPToken: (name: string) => request<MCPToken>('POST', '/api/mcp/tokens', { name }),
  deleteMCPToken: (id: number) => request<void>('DELETE', `/api/mcp/tokens/${id}`),
  mcpClient: (clientId: string, redirectUri: string, scope = '') =>
    request<MCPClientInfo>('GET', `/api/mcp/authorize?${new URLSearchParams({ client_id: clientId, redirect_uri: redirectUri, scope })}`),
  mcpAuthorize: (r: { client_id: string; redirect_uri: string; code_challenge: string; state: string; scope: string; allow: boolean }) =>
    request<{ redirect_to: string }>('POST', '/api/mcp/authorize', r),
};

/** A message to show for any thrown value, in the language in use. */
export function errorMessage(err: unknown): string {
  if (err instanceof ApiError) return serverText(err.message);
  return err instanceof Error ? err.message : String(err);
}
