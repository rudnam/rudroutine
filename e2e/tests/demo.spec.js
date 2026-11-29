// The demo: anyone can try the app with sample data, in English or
// Japanese, without an account (DEMO, on by default when sign-up is).
const { test, expect } = require('./fixtures');

/**
 * The morning routine's card on Today. Which routine is open depends on the
 * time of day (late in the day it's the evening's), so it's unfolded if it
 * isn't the current one.
 */
async function morning(page, name = 'Morning', previousDay = 'Previous day') {
  await expect(page.getByRole('button', { name: previousDay })).toBeVisible();
  const card = page.getByRole('article', { name });
  if (!(await card.isVisible())) await page.getByRole('button', { name: new RegExp(`^${name}`) }).click();
  await expect(card).toBeVisible();
  return card;
}

test('the introduction page opens a demo with sample data', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('link', { name: 'Try the demo' }).first().click();
  await expect(page.getByRole('note')).toContainText('This is a demo with sample data.');
  await expect((await morning(page)).getByRole('checkbox', { name: 'Make the bed' })).toBeAttached();
  await expect(page).toHaveURL(/\/app\/$/); // ?demo is gone, so a reload doesn't start another
  await expect(page.getByRole('banner')).toContainText('Demo');

  // It comes with weeks of history.
  await page.getByRole('link', { name: 'History' }).click();
  await expect(page.getByRole('article', { name: 'Morning' }).getByText(/^All done \d+ of \d+ days$/)).toBeVisible();

  // From the demo to an account of one's own.
  await page.getByRole('button', { name: 'Create your account' }).click();
  await expect(page.getByRole('heading', { name: 'Create an account' })).toBeVisible();
});

test('the sign-in screen offers the demo, and ending it signs out', async ({ page }) => {
  await page.goto('/app/');
  await page.getByRole('button', { name: 'Try the demo' }).click();
  await expect(page.getByRole('note')).toContainText('This is a demo with sample data.');
  await page.getByRole('button', { name: 'End demo' }).click();
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
});

test.describe('in Japanese', () => {
  test.use({ locale: 'ja-JP' });

  test('the demo is in Japanese', async ({ page }) => {
    await page.goto('/app/');
    await page.getByRole('button', { name: 'デモを試す' }).click();
    await expect(page.getByRole('note')).toContainText('サンプルデータのデモです。');
    await expect((await morning(page, '朝', '前の日')).getByRole('checkbox', { name: 'ベッドを整える' })).toBeAttached();
    await page.screenshot({ path: test.info().outputPath('demo-ja.png'), fullPage: true });
  });
});
