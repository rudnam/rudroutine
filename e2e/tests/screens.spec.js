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
    await expect(main.getByRole('status')).toBeVisible();
    await shot('3-today-done');
    await page.getByRole('link', { name: 'History' }).click();
    await expect(page.getByRole('heading', { name: 'History' })).toBeVisible();
    await shot('4-history');

    await page.getByRole('link', { name: 'Routines' }).click();
    await expect(page.getByRole('heading', { name: 'Routines' })).toBeVisible();
    await shot('5-routines');

    // Nothing may overflow sideways.
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    expect(overflow).toBeLessThanOrEqual(0);
  });
}
