// The introduction page: its widgets can be ticked like the Android ones,
// follow the time on the phone, and follow the language switch. Leading on
// to the app is in smoke.spec.js.
const { test, expect } = require('./fixtures');

// The phone's time starts at the visitor's: these tests fix it.
test.use({ timezoneId: 'UTC' });
const at = (page, h, m) => page.clock.setFixedTime(new Date(Date.UTC(2026, 10, 29, h, m)));

test('the routine on the introduction can be ticked', async ({ page }) => {
  await at(page, 6, 30);
  await page.goto('/');
  const morning = page.getByRole('article', { name: 'Morning' });
  await expect(morning.getByRole('checkbox', { checked: true })).toHaveCount(2);
  // "Morning done." is for screen readers (a live region); on screen, the ticks, count and sun say it.
  await expect(morning.getByRole('status')).toHaveText('');
  const height = (await page.locator('.home-screen').boundingBox()).height;
  for (const item of ['Stretch', 'Brush teeth', 'Wash face']) await morning.getByText(item).click();
  await expect(morning.getByRole('status')).toHaveText('Morning done.');
  await expect(morning.locator('.count')).toHaveText('5 / 5');
  // Like a real widget, it doesn't change size, so nothing below it moves.
  expect((await page.locator('.home-screen').boundingBox()).height).toBe(height);
  await expect(morning).toHaveClass(/all-done/);
  // Tapping again takes it back.
  await morning.getByText('Wash face').click();
  await expect(morning.getByRole('status')).toHaveText('');
  await expect(morning.locator('.count')).toHaveText('4 / 5');

  await page.getByRole('button', { name: '日本語' }).click();
  await expect(page.getByRole('article', { name: '朝' }).getByRole('checkbox', { name: 'ストレッチ' })).toBeChecked();
});

test('the introduction shows each of the Android widgets', async ({ page }) => {
  await at(page, 6, 30);
  await page.goto('/');
  const widgets = page.getByRole('region', { name: 'Five widgets that follow your day.' }).getByRole('figure');
  await expect(widgets).toHaveCount(5);
  for (const name of ['Today’s routine', 'Light', 'Next item', 'See-through', 'Next item, wide']) {
    await expect(widgets.getByText(name, { exact: true })).toBeVisible();
  }
  // They're pictures for the eye: screen readers and the keyboard use the one at the top.
  await expect(page.locator('.widget-wall input, .widget-wall button').first()).toHaveAttribute('tabindex', '-1');
});

test('the widgets on the introduction tick the same routine', async ({ page }) => {
  await at(page, 6, 30);
  await page.goto('/');
  const hero = page.getByRole('article', { name: 'Morning' });
  const wide = page.locator('.wg-strip');
  // The wide widget's big tick ticks its next item, everywhere.
  await expect(wide.locator('[data-next-name]')).toHaveText('Stretch');
  await wide.locator('[data-next-button]').click();
  await expect(hero.getByRole('checkbox', { name: 'Stretch' })).toBeChecked();
  // It doesn't just change: its tick fills in, then the next item rolls up.
  await expect(wide.locator('[data-next-button]')).toHaveClass(/ticked/);
  await expect(wide.locator('[data-next-name]')).toHaveText('Brush teeth');
  await expect(wide.locator('[data-next-name]')).toHaveClass(/roll/);
  await expect(wide.locator('[data-next-button]')).not.toHaveClass(/ticked/);
  // A tick in a list widget moves the next item on too.
  await page.locator('.wg-glass').getByText('Brush teeth').click();
  await expect(hero.getByRole('checkbox', { name: 'Brush teeth' })).toBeChecked();
  await wide.locator('[data-next-button]').click();
  await expect(hero.getByRole('status')).toHaveText('Morning done.');
  await expect(wide.locator('[data-next-name]')).toHaveText('Morning done.');
  await expect(wide.locator('[data-next-button]')).toBeDisabled();
});

test('the widgets show the routine for the time on the phone', async ({ page }) => {
  // It opens at the visitor's time: at 21:00, the evening.
  await at(page, 21, 0);
  await page.goto('/');
  const time = page.getByRole('slider', { name: 'Time on the phone' });
  await expect(page.locator('output[for="phone-time"]')).toHaveText('21:00');
  await expect(page.getByRole('article', { name: 'Evening' })).toHaveAttribute('data-sky', 'night');
  await expect(page.locator('.wg-strip [data-next-name]')).toHaveText('Get tomorrow ready');

  // Moved to lunchtime (minutes since 04:00), every widget moves on to that routine.
  await time.fill('520'); // 12:40
  await expect(page.locator('output[for="phone-time"]')).toHaveText('12:40');
  const lunch = page.getByRole('article', { name: 'Lunch break' });
  await expect(lunch).toHaveAttribute('data-sky', 'day');
  await expect(lunch.getByRole('checkbox')).toHaveCount(3);
  await expect(page.locator('.wg-next h3')).toHaveText('Lunch break');

  // Each routine keeps its ticks; and back to now.
  await lunch.getByText('Drink some water').click();
  await page.getByRole('button', { name: 'Back to now' }).click();
  await expect(page.getByRole('article', { name: 'Evening' })).toBeVisible();
  await time.fill('520');
  await expect(page.getByRole('article', { name: 'Lunch break' }).getByRole('checkbox', { name: 'Drink some water' })).toBeChecked();
});

test('the list widgets keep their size and show every item', async ({ page }) => {
  await at(page, 6, 30);
  await page.goto('/');
  const time = page.getByRole('slider', { name: 'Time on the phone' });
  const widgets = ['#try-routine', '.wg-card-fig .as-widget', '.wg-band', '.wg-next', '.wg-glass', '.wg-strip'];
  const sizes = async () => Promise.all(widgets.map(async (w) => Math.round((await page.locator(w).boundingBox()).height)));
  const morning = await sizes();
  // Each at its default size (widget_*_info.xml) on a phone four icons wide,
  // where n x m cells are (83n - 17) x (115m - 14) dp; 5-wide ones get all 4.
  for (const [widget, w, h] of [['.wg-card-fig .as-widget', 4, 3], ['.wg-band', 4, 3], ['.wg-next', 2, 2], ['.wg-glass', 4, 2], ['.wg-strip', 4, 1]]) {
    const box = await page.locator(widget).boundingBox();
    expect([Math.round(box.width), Math.round(box.height)], widget).toEqual([83 * w - 17, 115 * h - 14]);
  }
  // Lunch has three items, the evening four: like a real widget, none changes size.
  for (const minute of ['520', '1000']) {
    await time.fill(minute);
    expect(await sizes()).toEqual(morning);
  }
  // Ticked in the top widget, an item is in sight in every list (a list
  // scrolls to it when there are more items than fit).
  await time.fill('150');
  await page.getByRole('article', { name: 'Morning' }).getByText('Wash face').click();
  for (const widget of ['.wg-card-fig', '.wg-band', '.wg-glass']) {
    const list = page.locator(widget).locator('[data-r-items]');
    const item = list.locator('label.item', { hasText: 'Wash face' });
    await expect(item).toHaveClass(/done/);
    const [l, i] = [await list.boundingBox(), await item.boundingBox()];
    expect(i.y).toBeGreaterThanOrEqual(l.y - 1);
    expect(i.y + i.height).toBeLessThanOrEqual(l.y + l.height + 1);
  }
});
