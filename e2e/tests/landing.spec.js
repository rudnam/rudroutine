// The introduction page: its Morning card can be ticked like the app's,
// and it follows the language switch. Leading on to the app is in smoke.spec.js.
const { test, expect } = require('./fixtures');

test('the routine on the introduction can be ticked', async ({ page }) => {
  await page.goto('/');
  const morning = page.getByRole('article', { name: 'Morning' });
  await expect(morning.getByRole('checkbox', { checked: true })).toHaveCount(2);
  await expect(morning.getByRole('status')).toBeHidden();
  const height = (await page.locator('.home-screen').boundingBox()).height;
  for (const item of ['Stretch', 'Brush teeth', 'Wash face']) await morning.getByText(item).click();
  await expect(morning.getByRole('status')).toHaveText('Morning done.');
  await expect(morning.getByRole('status')).toBeVisible();
  // Like a real widget, it doesn't change size, so nothing below it moves.
  expect((await page.locator('.home-screen').boundingBox()).height).toBe(height);
  await expect(morning).toHaveClass(/all-done/);
  // Tapping again takes it back.
  await morning.getByText('Wash face').click();
  await expect(morning.getByRole('status')).toBeHidden();
  await expect(morning.locator('.count')).toHaveText('4 / 5');

  await page.getByRole('button', { name: '日本語' }).click();
  await expect(page.getByRole('article', { name: '朝' }).getByRole('checkbox', { name: 'ストレッチ' })).toBeChecked();
});

test('the introduction shows each of the Android widgets', async ({ page }) => {
  await page.goto('/');
  const widgets = page.getByRole('region', { name: 'Five widgets to choose from.' }).getByRole('figure');
  await expect(widgets).toHaveCount(5);
  for (const name of ['Today’s routine', 'Light', 'Next item', 'See-through', 'Next item, wide']) {
    await expect(widgets.getByText(name, { exact: true })).toBeVisible();
  }
});
