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
  const history = page.getByRole('article', { name: 'Morning' });
  await expect(history.getByRole('img', { name: /: 5 of 5 done$/ })).toHaveCount(1);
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
  await expect(page.getByRole('article', { name: 'Evening' }).getByRole('img', { name: /: 1 of 4 done$/ })).toHaveCount(1);
});

test('edit routines', async ({ page }) => {
  await signUp(page);
  await page.getByRole('link', { name: 'Routines' }).click();
  const evening = page.getByRole('article', { name: 'Evening' });
  await evening.getByLabel('New item').fill('Lay out clothes');
  await evening.getByRole('button', { name: 'Add' }).click();
  await expect(evening.getByLabel('Item name')).toHaveCount(5);
  await evening.getByRole('button', { name: 'Move Lay out clothes up' }).click();
  await expect(evening.getByLabel('Item name').nth(3)).toHaveValue('Lay out clothes');
  await evening.getByRole('button', { name: 'Remove Tidy up' }).click();
  await expect(evening.getByLabel('Item name')).toHaveCount(4);

  // The reminder can be turned off.
  await expect(evening.getByText('Your phone reminds you once at 22:30')).toBeVisible();
  await evening.getByLabel('Remind me').uncheck();
  await expect(evening.getByText('No reminder.')).toBeVisible();

  await page.getByRole('link', { name: 'Today' }).click();
  const today = await openRoutine(page, 'Evening');
  await expect(today.getByRole('checkbox')).toHaveCount(4);
  await expect(today.getByRole('checkbox').nth(2)).toHaveAccessibleName('Lay out clothes');

  await page.reload();
  await page.getByRole('link', { name: 'Routines' }).click();
  await expect(page.getByRole('article', { name: 'Evening' }).getByText('No reminder.')).toBeVisible();
});

test('connect Claude with a token', async ({ page }) => {
  await signUp(page);
  await page.getByRole('link', { name: 'Routines' }).click();
  const claude = page.getByRole('article', { name: 'Claude' });
  await expect(claude.getByTestId('mcp-url')).toHaveText(/\/mcp$/);
  await claude.getByRole('button', { name: 'Make a token instead' }).click();
  await expect(claude.getByTestId('mcp-token')).toHaveText(/^rmcp_/);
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
  const calendar = page.getByRole('group', { name: 'Morning, last 5 weeks' });
  await expect(calendar.locator('.cell.today')).toHaveAttribute('aria-label', /1 of 5 done/);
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
  // The tab bar stays clickable above the page, on a phone too.
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole('link', { name: 'Today' }).click();
  await expect(page.getByRole('button', { name: 'Previous day' })).toBeVisible();
  expect(await page.evaluate(() => window.moves)).toEqual(['forward', 'back', 'back']);
});
