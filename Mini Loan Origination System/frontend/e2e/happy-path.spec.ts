import { expect, test } from '@playwright/test';
import { login, shot } from './helpers';

// Full lifecycle across five roles: create, submit, approve, credit approve, disburse, core push, EXIT.
test('application moves from draft to EXIT with maker-checker roles', async ({ page }) => {
  await login(page, 'LO.ANITA');
  await expect(page.getByRole('heading', { name: /Good to see you/ })).toBeVisible();
  await shot(page, 'ui-01-dashboard');

  // 1. wizard: Rahul Verma had a REJECTED personal loan, so a new one is allowed
  await page.goto('/applications/new');
  await page.locator('#pick-q').fill('Rahul');
  await page.getByRole('cell', { name: 'Rahul Verma' }).click();
  await page.getByRole('button', { name: /Personal loan/ }).click();
  await page.locator('#l-branch').selectOption('BR005');
  await page.locator('#l-amt').fill('100000');
  await page.locator('#l-ten').fill('12');
  await page.locator('#l-inc').fill('30000');
  await page.locator('#l-obl').fill('5000');
  await expect(page.getByText('All rules pass')).toBeVisible();
  await expect(page.getByText('8,884.88').first()).toBeVisible();
  await shot(page, 'ui-02-wizard-live-assessment');
  await page.getByRole('button', { name: 'Continue' }).click();
  await page.getByRole('button', { name: 'Save and submit' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Submit application' }).click();
  await expect(page).toHaveURL(/\/applications\/\d+$/);
  await expect(page.getByText('Under Review').first()).toBeVisible();
  const url = page.url();
  const number = (await page.locator('[class*="appNumber"]').textContent())!.trim();
  await shot(page, 'ui-03-application-under-review');

  // 2. reviewer approves (a different user: maker-checker)
  await login(page, 'RV.MEERA');
  await page.goto('/review');
  await expect(page.getByText(number)).toBeVisible();
  await shot(page, 'ui-04-review-queue');
  await page.goto(url);
  await page.getByRole('button', { name: 'Approve' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Approve' }).click();
  await expect(page.getByText('credit approval pending')).toBeVisible();

  // 3. credit officer submits credit approval: the Application Form is generated
  await login(page, 'CO.FARHAN');
  await page.goto(url);
  await page.getByRole('button', { name: 'Submit credit approval' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Submit credit approval' }).click();
  await expect(page.getByRole('cell', { name: 'Application Form' })).toBeVisible();
  await shot(page, 'ui-05-application-form-generated');

  // 4. disbursement officer disburses with typed confirmation
  await login(page, 'DO.KAVYA');
  await page.goto('/disbursement');
  await shot(page, 'ui-06-disbursement-queue');
  await page.getByRole('row').filter({ hasText: number }).getByRole('button', { name: 'Disburse' }).click();
  await page.locator('#d-confirm').fill(number.slice(-4));
  await shot(page, 'ui-07-disburse-confirm');
  await page.getByRole('dialog').getByRole('button', { name: /Disburse/ }).click();
  await expect(page).toHaveURL(/\/receipt$/);
  await expect(page.getByText(/DSB-\d{8}-BR005-[A-Z2-7]{6}/).first()).toBeVisible();
  await shot(page, 'ui-08-receipt');

  // 5. admin runs CoreDataPush: EXIT, reconciliation clean
  await login(page, 'ADMIN');
  await page.goto('/core-banking');
  await page.getByRole('button', { name: 'Run CoreDataPush now' }).click();
  await expect(page.getByText(/Reconciled/)).toBeVisible();
  await shot(page, 'ui-09-core-banking-reconciliation');
  await page.goto(url + '?tab=history');
  await expect(page.getByText('Pushed to NG_CORE_BANKING').first()).toBeVisible();
  await shot(page, 'ui-10-history-timeline');
});
