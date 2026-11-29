import { expect, test } from '@playwright/test';
import { login, shot } from './helpers';

test('ineligible draft is rejected at submission with every failed rule shown', async ({ page }) => {
  await login(page, 'LO.RAVI');
  await page.goto('/applications?q=Diya');
  await page.getByRole('cell', { name: /PL\/BR002/ }).first().click();
  await page.getByRole('button', { name: 'Submit', exact: true }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Submit', exact: true }).click();
  await expect(page.getByRole('region', { name: 'Rejection reasons' })).toBeVisible();
  await expect(page.getByText(/age range/i).first()).toBeVisible();
  await shot(page, 'ui-11-rejected-at-submission');
});

test('duplicate mobile shows a card linking to the existing customer', async ({ page }) => {
  await login(page, 'LO.ANITA');
  await page.goto('/customers');
  await page.getByRole('button', { name: 'New customer' }).click();
  await page.locator('#c-name').fill('Copy Cat');
  await page.locator('#c-dob').fill('1990-01-01');
  await page.locator('#c-mob').fill('9876500010');
  await page.locator('#c-a1').fill('12 MG Road');
  await page.locator('#c-city').fill('Pune');
  await page.locator('#c-state').fill('Maharashtra');
  await page.locator('#c-pin').fill('411001');
  await page.locator('#c-pan').fill('QQQPQ1234Q');
  await page.locator('#c-aad').fill('234567890124');
  await page.getByRole('button', { name: 'Create customer' }).click();
  await expect(page.getByText('This customer already exists')).toBeVisible();
  await expect(page.getByText(/Aarav Sharma/).first()).toBeVisible();
  await shot(page, 'ui-12-duplicate-mobile');
});

test('management screens render', async ({ page }) => {
  await login(page, 'ADMIN');
  await page.goto('/reports/R2A_PRODUCT_PIPELINE');
  await expect(page.getByText('Applications by product and status')).toBeVisible();
  await shot(page, 'ui-13-report-pipeline');
  await page.getByRole('button', { name: 'View SQL' }).click();
  await expect(page.getByText('SQL from sql/reports.sql')).toBeVisible();
  await shot(page, 'ui-14-view-sql');
  await page.goto('/utilities');
  await page.getByRole('button', { name: 'Run utility now' }).click();
  await expect(page.getByText(/Overdue Review success/i)).toBeVisible();
  await shot(page, 'ui-15-utilities');
  await page.goto('/admin');
  await expect(page.getByText('Version history')).toBeVisible();
  await shot(page, 'ui-16-admin-product-rules');
  await page.goto('/verification');
  await page.getByRole('button', { name: 'Run all scenarios' }).click();
  await expect(page.getByText(/of 14 passed/)).toBeVisible({ timeout: 100_000 });
  await shot(page, 'ui-17-verification-center');
});
