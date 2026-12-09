// Screenshots of the main screens at phone and desktop width. They land in
// e2e/test-results/ (and in CI's artifacts), so you can look at a change
// without running anything. Add your own screens here.
const { test, expect, signUp } = require('./fixtures');

for (const [name, viewport] of [
  ['phone', { width: 390, height: 844 }],
  ['desktop', { width: 1280, height: 800 }],
]) {
  test(`screens at ${name} width`, async ({ page }) => {
    await page.setViewportSize(viewport);
    const shot = (label) => page.screenshot({ path: test.info().outputPath(`${name}-${label}.png`), fullPage: true, animations: 'disabled' });

    // Without motion, the introduction's sections show at once instead of as
    // they scroll into view, so a full-page shot has them all.
    await page.emulateMedia({ reducedMotion: 'reduce' });
    // The introduction's widgets show the routine for the visitor's time: a morning, so shots compare.
    await page.clock.setFixedTime(new Date(new Date().setHours(6, 30, 0, 0)));
    await page.goto('/');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await shot('0-introduction');
    // In Japanese too, then back: the choice carries over to the app.
    await page.getByRole('button', { name: '日本語' }).click();
    await expect(page.getByRole('link', { name: 'はじめる' }).first()).toBeVisible();
    await shot('0-introduction-ja');
    await page.getByRole('button', { name: 'English' }).click();

    await page.goto('/app/');
    await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    await shot('1-sign-in');

    await signUp(page);
    // Today, part done, whichever routine it's time for.
    const main = page.locator('article.routine.main');
    await main.getByRole('checkbox').first().check({ force: true });
    await main.getByRole('checkbox').nth(1).check({ force: true });
    await expect(main.getByRole('checkbox', { checked: true })).toHaveCount(2);
    await shot('2-today');

    // Ticking all of one routine, and setting another aside, for History.
    for (const box of await main.getByRole('checkbox').all()) await box.check({ force: true });
    // Done is said to screen readers; on screen, the ticks, count and sun say it.
    await expect(main.getByRole('status').filter({ hasText: /done\./ })).toHaveCount(1);
    await shot('3-today-done');
    // Three weeks behind it, an item moved to another routine and one taken
    // out, so History has something to show.
    const td = await (await page.request.get('/api/today')).json();
    const back = (n) => {
      const d = new Date(`${td.day}T00:00:00Z`);
      d.setUTCDate(d.getUTCDate() - n);
      return d.toISOString().slice(0, 10);
    };
    for (let n = 21; n >= 1; n--) {
      const ticks = td.routines.flatMap((r) => r.items.filter((_, i) => (n * 7 + i * 3) % 10 < 7 + (i % 3)));
      await Promise.all(ticks.map((it) => page.request.put('/api/checks', { data: { item_id: it.id, day: back(n), done: true } })));
    }
    const [morning, evening] = td.routines;
    await page.request.post(`/api/items/${morning.items[2].id}/move`, { data: { routine_id: evening.id } });
    await page.request.delete(`/api/items/${morning.items[morning.items.length - 1].id}`);
    await page.getByRole('link', { name: 'History' }).click();
    await expect(page.getByRole('heading', { name: 'History' })).toBeVisible();
    await expect(page.locator('.habit-day.done').first()).toBeVisible();
    await shot('4-history');
    await page.getByRole('button', { name: 'Past habits' }).click();
    await expect(page.getByRole('button', { name: 'Past habits' })).toHaveAttribute('aria-expanded', 'true');
    // Scrolled down, as one would, so the bar at the bottom doesn't cover the list.
    await page.mouse.move(0, 0);
    await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight));
    await shot('4a-history-past');
    // A habit's whole history: the one moved to the evening.
    await page.getByRole('article', { name: 'Evening' }).getByRole('link', { name: /^Stretch/ }).click();
    await expect(page.locator('.calendar .habit-day.done').first()).toBeVisible();
    await shot('4b-habit');

    await page.getByRole('link', { name: 'Routines' }).click();
    await expect(page.getByRole('heading', { name: 'Routines' })).toBeVisible();
    await shot('5-routines');

    // A routine opened for editing.
    const first = page.locator('article.editor').first();
    await first.locator('.routine-summary').click();
    await expect(first.getByLabel('Routine name')).toBeVisible();
    await first.scrollIntoViewIfNeeded();
    await first.screenshot({ path: test.info().outputPath(`${name}-5a-routine-open.png`), animations: 'disabled' });

    // Dragging an item, caught halfway.
    const grip = await first.locator('.grip').nth(2).boundingBox();
    await page.mouse.move(grip.x + grip.width / 2, grip.y + grip.height / 2);
    await page.mouse.down();
    await page.mouse.move(grip.x + grip.width / 2, grip.y - grip.height * 1.3, { steps: 6 });
    await first.screenshot({ path: test.info().outputPath(`${name}-5b-dragging.png`) });
    await page.mouse.up();

    // Taking an item out, with the offer to undo it.
    await first.getByRole('button', { name: /^Remove / }).first().click();
    await expect(page.getByRole('button', { name: 'Undo' })).toBeVisible();
    await page.screenshot({ path: test.info().outputPath(`${name}-5c-undo.png`), animations: 'disabled' });
    await page.getByRole('button', { name: 'Undo' }).click();

    // Making a routine: the form, with a few items drafted.
    await page.getByRole('button', { name: 'Add a routine' }).click();
    const form = page.getByRole('article', { name: 'New routine' });
    await form.getByLabel('Name').fill('Gym');
    for (const item of ['Pack shoes', 'Fill water bottle', 'Towel']) {
      await form.getByLabel('New item').fill(item);
      await form.getByLabel('New item').press('Enter');
    }
    await form.getByLabel('Remind me').check();
    await form.scrollIntoViewIfNeeded();
    await page.screenshot({ path: test.info().outputPath(`${name}-6-new-routine.png`), animations: 'disabled' });
    await form.getByRole('button', { name: 'Cancel' }).click();

    await page.getByRole('link', { name: 'Settings' }).click();
    await expect(page.getByRole('heading', { name: 'Settings' })).toBeVisible();
    await shot('6b-settings');

    // The other theme from the device's (light here), picked in Appearance.
    await page.getByRole('article', { name: 'Appearance' }).getByRole('radiogroup').getByText('Dark', { exact: true }).click();
    await page.goto('/app/');
    await expect(page.locator('article.routine.main')).toBeVisible();
    await shot('7-today-dark');
    await page.getByRole('link', { name: 'Routines' }).click();
    await expect(page.getByRole('heading', { name: 'Routines' })).toBeVisible();
    await shot('8-routines-dark');

    // Nothing may overflow sideways.
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    expect(overflow).toBeLessThanOrEqual(0);
  });
}
