const { test, expect, signUp } = require('./fixtures');

/** The routine's card on Today, unfolding it if it isn't the current one. */
async function openRoutine(page, name) {
  // Today first: coming from Routines, its cards (also articles named after the routine) may still be showing.
  await expect(page.getByRole('button', { name: 'Previous day' })).toBeVisible();
  const card = page.getByRole('article', { name });
  if (!(await card.isVisible())) await page.getByRole('button', { name: new RegExp(`^${name}`) }).click();
  await expect(card).toBeVisible();
  return card;
}

/** A routine's card on the Routines page, opened for editing. */
async function openEditor(page, name) {
  const card = page.getByRole('article', { name });
  const summary = card.getByRole('button', { name: new RegExp(`^${name}`) });
  if ((await summary.getAttribute('aria-expanded')) !== 'true') await summary.click();
  await expect(card.getByLabel('Routine name')).toBeVisible();
  return card;
}

/** The item names in a routine's editor, top to bottom. */
const itemNames = (card) => card.getByLabel('Item name').evaluateAll((inputs) => inputs.map((i) => i.value));

test('tick a routine, set one aside, and see it in history', async ({ page }) => {
  await signUp(page);
  const morning = await openRoutine(page, 'Morning');
  for (const item of ['Make the bed', 'Drink a glass of water', 'Stretch', 'Brush teeth', 'Wash face']) {
    await expect(morning.getByRole('checkbox', { name: item })).not.toBeChecked();
  }
  await morning.getByText('Make the bed').click();
  await morning.getByText('Drink a glass of water').click();
  await expect(morning.getByLabel('2 of 5 done')).toBeVisible();
  // Tapping again takes it back.
  await morning.getByText('Drink a glass of water').click();
  await expect(morning.getByLabel('1 of 5 done')).toBeVisible();

  for (const item of ['Drink a glass of water', 'Stretch', 'Brush teeth', 'Wash face']) await morning.getByText(item).click();
  await expect(morning.getByRole('status')).toHaveText('Morning done.');
  // Read to screen readers only: no "Morning done." line on screen.
  expect((await morning.getByRole('status').boundingBox()).height).toBeLessThanOrEqual(1);

  // It's saved: a reload shows the same.
  await page.reload();
  const again = await openRoutine(page, 'Morning');
  await expect(again.getByRole('checkbox', { name: 'Stretch' })).toBeChecked();

  // Not today, and undo.
  const evening = await openRoutine(page, 'Evening');
  await evening.getByRole('button', { name: 'Not today' }).click();
  await expect(evening.getByText('Set aside for today.')).toBeVisible();
  await evening.getByRole('button', { name: 'Undo' }).click();
  await expect(evening.getByRole('checkbox', { name: 'Tidy up' })).toBeVisible();

  await page.getByRole('link', { name: 'History' }).click();
  // Each habit has had one day, today, and it's done.
  const history = page.getByRole('article', { name: 'Morning' });
  await expect(history.getByRole('img', { name: /: done 1 of 1 days$/ })).toHaveCount(5);
  await expect(history.getByText('1 of 1')).toHaveCount(5);
});

test('tick something forgotten yesterday', async ({ page }) => {
  await signUp(page);
  await page.getByRole('button', { name: 'Previous day' }).click();
  await expect(page.getByRole('button', { name: 'Back to today' })).toBeVisible();
  // On a past day every routine is open.
  const evening = page.getByRole('article', { name: 'Evening' });
  await evening.getByText('Brush teeth').click();
  await expect(evening.getByLabel('1 of 4 done')).toBeVisible();
  await expect(evening.getByRole('button', { name: 'Not this day' })).toBeVisible();
  // Two days back, then forward one at a time: the second step is today again.
  await page.getByRole('button', { name: 'Previous day' }).click();
  await page.getByRole('button', { name: 'Next day' }).click();
  await expect(page.getByRole('article', { name: 'Evening' }).getByLabel('1 of 4 done')).toBeVisible();
  await page.getByRole('button', { name: 'Next day' }).click();
  await expect(page.getByRole('button', { name: 'Back to today' })).toBeHidden();
  await expect(page.getByRole('button', { name: 'Next day' })).toBeDisabled();
  await page.getByRole('link', { name: 'History' }).click();
  // Yesterday counts: done once, and the other evening items missed once.
  const evening2 = page.getByRole('article', { name: 'Evening' });
  await expect(evening2.getByRole('img', { name: 'Brush teeth: done 1 of 1 days' })).toBeVisible();
  await expect(evening2.getByRole('img', { name: 'Tidy up: done 0 of 1 days' })).toBeVisible();
});

test('edit routines', async ({ page }) => {
  await signUp(page);
  await page.getByRole('link', { name: 'Routines' }).click();
  // Folded, each says what it is.
  await expect(page.getByRole('button', { name: /^Evening/ })).toContainText('Every day · 4 items');
  const evening = await openEditor(page, 'Evening');
  await evening.getByLabel('New item').fill('Lay out clothes');
  await evening.getByRole('button', { name: 'Add' }).click();
  await expect(evening.getByLabel('Item name')).toHaveCount(5);
  // Dragged by its handle to the top...
  const handle = evening.getByRole('button', { name: 'Reorder Lay out clothes' });
  await evening.getByRole('list').scrollIntoViewIfNeeded();
  const from = await handle.boundingBox();
  const top = await evening.getByLabel('Item name').first().boundingBox();
  await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2);
  await page.mouse.down();
  await page.mouse.move(from.x + from.width / 2, top.y, { steps: 12 });
  await page.mouse.up();
  await expect.poll(() => itemNames(evening)).toEqual(['Lay out clothes', 'Tidy up', 'Get tomorrow ready', 'Brush teeth', 'Put the phone away']);
  // ...and one step down with the keyboard, keeping the focus.
  await handle.focus();
  await page.keyboard.press('ArrowDown');
  await expect.poll(() => itemNames(evening)).toEqual(['Tidy up', 'Lay out clothes', 'Get tomorrow ready', 'Brush teeth', 'Put the phone away']);
  await expect(handle).toBeFocused();
  await page.reload();
  await openEditor(page, 'Evening');
  await expect.poll(() => itemNames(evening)).toEqual(['Tidy up', 'Lay out clothes', 'Get tomorrow ready', 'Brush teeth', 'Put the phone away']);

  // Enter saves a new name; Escape takes the typing back.
  await evening.getByLabel('Item name').first().fill('Tidy the desk');
  await evening.getByLabel('Item name').first().press('Enter');
  await expect(evening.getByLabel('Item name').first()).not.toBeFocused();
  await evening.getByLabel('Item name').nth(1).fill('Oops');
  await evening.getByLabel('Item name').nth(1).press('Escape');
  await expect(evening.getByLabel('Item name').nth(1)).toHaveValue('Lay out clothes');

  // Taking an item out can be undone; then it goes for good.
  await evening.getByRole('button', { name: 'Remove Tidy the desk' }).click();
  await expect(page.getByRole('status').filter({ hasText: 'Removed Tidy the desk' })).toBeVisible();
  await page.getByRole('button', { name: 'Undo' }).click();
  // The offer sinks away, then is gone.
  await expect(page.locator('.toast')).toHaveCount(0);
  await expect.poll(() => itemNames(evening)).toEqual(['Tidy the desk', 'Lay out clothes', 'Get tomorrow ready', 'Brush teeth', 'Put the phone away']);
  await evening.getByRole('button', { name: 'Remove Tidy the desk' }).click();
  await expect(evening.getByLabel('Item name')).toHaveCount(4);
  // Another change sends the removal at once, without waiting for the offer to run out.
  await evening.getByRole('button', { name: 'Reorder Brush teeth' }).focus();
  await page.keyboard.press('ArrowUp');
  await expect(page.getByRole('status').filter({ hasText: 'Removed' })).toHaveCount(0);
  await expect.poll(() => itemNames(evening)).toEqual(['Lay out clothes', 'Brush teeth', 'Get tomorrow ready', 'Put the phone away']);

  // The reminder is at the start and moves with it; it can be turned off,
  // and on the web it says where it comes from.
  await expect(evening.getByText('The Android app reminds you at 20:00, when it starts')).toBeVisible();
  await evening.getByLabel('Shows from').fill('20:30');
  await expect(evening.getByText('The Android app reminds you at 20:30, when it starts')).toBeVisible();
  await evening.getByLabel('Remind me').uncheck();
  await expect(evening.getByText('No reminder.')).toBeVisible();

  await page.getByRole('link', { name: 'Today' }).click();
  const today = await openRoutine(page, 'Evening');
  await expect(today.getByRole('checkbox')).toHaveCount(4);
  await expect(today.getByRole('checkbox').first()).toHaveAccessibleName('Lay out clothes');

  await page.reload();
  await page.getByRole('link', { name: 'Routines' }).click();
  await expect((await openEditor(page, 'Evening')).getByText('No reminder.')).toBeVisible();
});

test('a routine only on some days of the week', async ({ page }) => {
  await signUp(page);
  await page.getByRole('link', { name: 'Routines' }).click();
  const evening = await openEditor(page, 'Evening');
  const days = evening.getByRole('group', { name: 'Days of the week' });
  // The user's today (a day starts at 04:00 in their time zone), as the picker names it.
  const { day } = await (await page.request.get('/api/today')).json();
  const todayName = new Date(`${day}T00:00:00Z`).toLocaleDateString('en', { weekday: 'long', timeZone: 'UTC' });
  // Off today.
  await days.getByRole('button', { name: todayName }).click();
  await expect(days.getByRole('button', { name: todayName })).toHaveAttribute('aria-pressed', 'false');
  await expect(page.getByRole('button', { name: /^Evening/ })).not.toContainText('Every day');
  // The last day on can't be turned off.
  const on = await days.getByRole('button', { pressed: true }).evaluateAll((bs) => bs.map((b) => b.getAttribute('aria-label')));
  for (const n of on) await days.getByRole('button', { name: n }).click();
  await expect(days.getByRole('button', { pressed: true })).toHaveCount(1);

  await page.getByRole('link', { name: 'Today' }).click();
  await expect(page.getByRole('button', { name: 'Previous day' })).toBeVisible();
  await expect(page.getByText('Morning').first()).toBeVisible();
  await expect(page.getByText('Evening')).toHaveCount(0);
  // In History, nothing was expected of the evening today; of the morning, it was.
  await page.getByRole('link', { name: 'History' }).click();
  await expect(page.getByRole('article', { name: 'Evening' }).locator(`.habit-day[data-day="${day}"]`).first()).toHaveClass(/^habit-day\s*$/);
  await expect(page.getByRole('article', { name: 'Morning' }).locator(`.habit-day[data-day="${day}"]`).first()).toHaveClass(/missed/);
});

test('delete a routine, undo, then delete it for good', async ({ page }) => {
  await signUp(page);
  await page.getByRole('link', { name: 'Routines' }).click();
  await (await openEditor(page, 'Evening')).getByRole('button', { name: 'Delete routine' }).click();
  await expect(page.getByRole('article', { name: 'Evening' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Undo' }).click();
  await expect(page.getByRole('article', { name: 'Evening' })).toBeVisible();
  await (await openEditor(page, 'Evening')).getByRole('button', { name: 'Delete routine' }).click();
  // Leaving the page sends it.
  const deleted = page.waitForResponse((r) => r.request().method() === 'DELETE' && r.url().includes('/api/routines/'));
  await page.getByRole('link', { name: 'Today' }).click();
  expect((await deleted).status()).toBe(204);
  await page.reload();
  await page.getByRole('link', { name: 'Routines' }).click();
  await expect(page.getByRole('article', { name: 'Morning' })).toBeVisible();
  await expect(page.getByRole('article', { name: 'Evening' })).toHaveCount(0);
});

test('a deleted routine stays in History, as past habits', async ({ page }) => {
  await signUp(page);
  // Something done yesterday, so the evening has a day behind it.
  await page.getByRole('button', { name: 'Previous day' }).click();
  await page.getByRole('article', { name: 'Evening' }).getByText('Brush teeth').click();
  await expect(page.getByRole('article', { name: 'Evening' }).getByLabel('1 of 4 done')).toBeVisible();
  await page.getByRole('link', { name: 'Routines' }).click();
  await (await openEditor(page, 'Evening')).getByRole('button', { name: 'Delete routine' }).click();
  const deleted = page.waitForResponse((r) => r.request().method() === 'DELETE' && r.url().includes('/api/routines/'));
  await page.getByRole('link', { name: 'History' }).click();
  expect((await deleted).status()).toBe(204);
  await page.reload();

  // Folded away until asked for, and no score: when, and for how long.
  await expect(page.getByRole('article', { name: 'Evening' })).toHaveCount(0);
  const past = page.getByRole('button', { name: 'Past habits' });
  await expect(past).toHaveAttribute('aria-expanded', 'false');
  await expect(past).toContainText('4');
  await expect(page.getByText('Tidy up')).toHaveCount(0);
  await past.click();
  await expect(page.getByText('Tidy up')).toBeVisible();
  await expect(page.getByText(/^Evening · .+ · 1 day$/).first()).toBeVisible();
});

test('move an item to another routine; History keeps it as one habit', async ({ page }) => {
  await signUp(page);
  const morning = await openRoutine(page, 'Morning');
  await morning.getByText('Stretch').click();
  await expect(morning.getByLabel('1 of 5 done')).toBeVisible();

  await page.getByRole('link', { name: 'Routines' }).click();
  const editor = await openEditor(page, 'Morning');
  await editor.getByLabel('Move Stretch to').selectOption({ label: 'Evening' });
  await expect(editor.getByLabel('Item name')).toHaveCount(4);
  const evening = await openEditor(page, 'Evening');
  await expect.poll(() => itemNames(evening)).toEqual(['Tidy up', 'Get tomorrow ready', 'Brush teeth', 'Put the phone away', 'Stretch']);

  // Ticked today before it moved: still ticked, in the evening now.
  await page.getByRole('link', { name: 'Today' }).click();
  const eveningToday = await openRoutine(page, 'Evening');
  await expect(eveningToday.getByRole('checkbox', { name: 'Stretch' })).toBeChecked();
  await page.getByRole('link', { name: 'History' }).click();
  await expect(page.getByRole('article', { name: 'Evening' }).getByRole('img', { name: 'Stretch: done 1 of 1 days' })).toBeVisible();
  await expect(page.getByRole('article', { name: 'Morning' }).getByText('Stretch')).toHaveCount(0);

  // Its whole history, a month at a time, says where it came from.
  await page.getByRole('article', { name: 'Evening' }).getByRole('link', { name: /^Stretch/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Stretch' })).toBeVisible();
  await expect(page.getByText('Evening · since')).toBeVisible();
  await expect(page.getByText(/^Moved from Morning on /)).toBeVisible();
  await expect(page.locator('.calendar .habit-day.done')).toHaveCount(1);
  await page.getByRole('link', { name: 'History' }).first().click();
  await expect(page.getByRole('heading', { level: 1, name: 'History' })).toBeVisible();
});

test('make a routine with its items', async ({ page }) => {
  await signUp(page);
  await page.getByRole('link', { name: 'Routines' }).click();
  await page.getByRole('button', { name: 'Add a routine' }).click();
  const form = page.getByRole('article', { name: 'New routine' });
  // The name is where typing starts.
  await expect(form.getByLabel('Name')).toBeFocused();
  await expect(form.getByRole('button', { name: 'Create routine' })).toBeDisabled();
  await form.getByLabel('Name').fill('Gym');
  await form.getByLabel('Shows from').fill('18:00');

  // Enter adds an item; a pasted list adds one per line.
  await form.getByLabel('New item').fill('Pack shoes');
  await form.getByLabel('New item').press('Enter');
  await form.getByLabel('New item').focus();
  await page.evaluate(() => {
    const data = new DataTransfer();
    data.setData('text/plain', '- Fill water bottle\n- Towel\n- Headphones');
    document.activeElement.dispatchEvent(new ClipboardEvent('paste', { clipboardData: data, bubbles: true, cancelable: true }));
  });
  await expect(form.getByRole('listitem')).toHaveCount(4);
  await form.getByRole('button', { name: 'Remove Headphones' }).click();
  // Typed but not added: still part of it.
  await form.getByLabel('New item').fill('Lock');

  // A reminder is at the routine's start.
  await form.getByLabel('Remind me').check();
  await expect(form.getByText('The Android app reminds you at 18:00, when it starts')).toBeVisible();
  await form.getByRole('button', { name: 'Create routine' }).click();

  await expect(form).toHaveCount(0);
  const gym = page.getByRole('article', { name: 'Gym' });
  // Made, it opens.
  await expect(gym.getByLabel('Item name')).toHaveCount(4);
  await expect(gym.getByLabel('Item name').nth(3)).toHaveValue('Lock');
  await expect(gym.getByText('The Android app reminds you at 18:00, when it starts')).toBeVisible();

  await page.reload();
  await expect((await openEditor(page, 'Gym')).getByLabel('Item name').first()).toHaveValue('Pack shoes');

  // Cancel leaves nothing behind.
  await page.getByRole('button', { name: 'Add a routine' }).click();
  await page.getByRole('article', { name: 'New routine' }).getByLabel('Name').fill('Never mind');
  await page.getByRole('button', { name: 'Cancel' }).click();
  await expect(page.getByRole('article', { name: 'Never mind' })).toHaveCount(0);
});

test('pick light or dark, or follow the device', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'light' });
  await signUp(page);
  await page.getByRole('link', { name: 'Settings' }).click();
  const appearance = page.getByRole('article', { name: 'Appearance' });
  const bg = () => page.evaluate(() => getComputedStyle(document.body).backgroundColor);
  await expect(appearance.getByRole('radio', { name: 'Auto' })).toBeChecked();
  expect(await bg()).toBe('rgb(245, 240, 234)');

  await appearance.getByRole('radiogroup').getByText('Dark', { exact: true }).click();
  // The new colours fade in (a view transition), so the change lands a frame later.
  await expect.poll(bg).toBe('rgb(28, 21, 18)');
  // Kept in this browser.
  await page.reload();
  await expect(page.getByRole('article', { name: 'Appearance' }).getByRole('radio', { name: 'Dark' })).toBeChecked();
  expect(await bg()).toBe('rgb(28, 21, 18)');

  // Light holds even on a dark device; Auto follows it.
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.getByRole('article', { name: 'Appearance' }).getByRole('radiogroup').getByText('Light', { exact: true }).click();
  await expect.poll(bg).toBe('rgb(245, 240, 234)');
  await page.getByRole('article', { name: 'Appearance' }).getByRole('radiogroup').getByText('Auto', { exact: true }).click();
  await expect.poll(bg).toBe('rgb(28, 21, 18)');
});

test('connect Claude with a token', async ({ page }) => {
  await signUp(page);
  await page.getByRole('link', { name: 'Settings' }).click();
  const claude = page.getByRole('article', { name: 'Claude' });
  await expect(claude.getByTestId('mcp-url')).toHaveText(/\/mcp$/);
  await page.context().grantPermissions(['clipboard-read', 'clipboard-write']);
  await claude.getByRole('button', { name: 'Copy address' }).click();
  await expect(claude.getByRole('button', { name: 'Copied' })).toBeVisible();
  // Over plain HTTP (as here, http://server:8080) there's no Clipboard API to
  // read back; the button copies the selected address instead.
  const copied = await page.evaluate(() =>
    window.isSecureContext ? navigator.clipboard.readText() : String(getSelection()),
  );
  expect(copied).toMatch(/\/mcp$/);
  await claude.getByRole('button', { name: 'Make a token instead' }).click();
  await expect(claude.getByTestId('mcp-token')).toHaveText(/^rmcp_/);
  await expect(claude.getByRole('button', { name: 'Copy token' })).toBeVisible();
  await expect(claude.getByRole('list', { name: 'Connections' }).getByRole('listitem')).toHaveCount(1);
  page.once('dialog', (d) => d.accept());
  await claude.getByRole('button', { name: 'Disconnect' }).click();
  await expect(claude.getByRole('list', { name: 'Connections' })).toHaveCount(0);
});

test('tabs opened before draw at once, and show changes made since', async ({ page }) => {
  await signUp(page);
  const morning = await openRoutine(page, 'Morning');
  await page.getByRole('link', { name: 'History' }).click();
  await expect(page.getByRole('heading', { name: 'History' })).toBeVisible();
  await page.getByRole('link', { name: 'Routines' }).click();
  await expect(page.getByRole('heading', { name: 'Routines' })).toBeVisible();

  // From here on, "Loading…" must never show: each tab draws what it had.
  await page.evaluate(() => {
    window.sawLoading = false;
    new MutationObserver(() => {
      if (document.body.textContent.includes('Loading…')) window.sawLoading = true;
    }).observe(document.body, { childList: true, subtree: true, characterData: true });
  });
  await page.getByRole('link', { name: 'Today' }).click();
  await expect(page.getByRole('button', { name: 'Previous day' })).toBeVisible();
  if (!(await morning.isVisible())) await page.getByRole('button', { name: /^Morning/ }).click();
  await morning.getByText('Make the bed').click();
  await expect(morning.getByLabel('1 of 5 done')).toBeVisible();

  // History drew from what it had, then caught up with the tick.
  await page.getByRole('link', { name: 'History' }).click();
  await expect(page.getByRole('article', { name: 'Morning' }).getByRole('img', { name: 'Make the bed: done 1 of 1 days' })).toBeVisible();
  expect(await page.evaluate(() => window.sawLoading)).toBe(false);
});

test('moving between tabs slides the way the tabs go', async ({ page }) => {
  await signUp(page);
  await expect(page.getByRole('button', { name: 'Previous day' })).toBeVisible();
  // Records the direction of each move as it starts (router.ts sets it).
  await page.evaluate(() => {
    window.moves = [];
    new MutationObserver(() => {
      const nav = document.documentElement.dataset.nav;
      if (nav) window.moves.push(nav);
    }).observe(document.documentElement, { attributes: true, attributeFilter: ['data-nav'] });
  });
  await page.getByRole('link', { name: 'Routines' }).click();
  await expect(page.getByRole('heading', { name: 'Routines' })).toBeVisible();
  await page.getByRole('link', { name: 'History' }).click();
  await expect(page.getByRole('heading', { name: 'History' })).toBeVisible();
  // A habit's history is a level down: it slides in forward, and back out.
  await page.locator('a.habit').first().click();
  await expect(page.locator('.habit-page')).toBeVisible();
  await page.locator('a.back').click();
  await expect(page.getByRole('heading', { name: 'History' })).toBeVisible();
  // The tab bar stays clickable above the page, on a phone too, and every tab's name fits on a narrow one.
  await page.setViewportSize({ width: 360, height: 780 });
  const bar = await page.getByRole('navigation', { name: 'Pages' }).boundingBox();
  expect(bar.x).toBeGreaterThanOrEqual(0);
  expect(bar.x + bar.width).toBeLessThanOrEqual(360);
  // Every tab, name and all, inside the bar.
  for (const name of ['Today', 'History', 'Routines', 'Settings']) {
    const tab = await page.getByRole('link', { name }).boundingBox();
    expect(tab.x).toBeGreaterThanOrEqual(bar.x);
    expect(tab.x + tab.width).toBeLessThanOrEqual(bar.x + bar.width);
  }
  await page.getByRole('link', { name: 'Today' }).click();
  await expect(page.getByRole('button', { name: 'Previous day' })).toBeVisible();
  expect(await page.evaluate(() => window.moves)).toEqual(['forward', 'back', 'forward', 'back', 'back']);
});
