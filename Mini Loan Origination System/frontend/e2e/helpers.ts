import { expect, type Page } from '@playwright/test';
import path from 'node:path';

export const PASSWORD = process.env.DEMO_USER_PASSWORD ?? 'Lending#Desk2026';
const EVIDENCE = path.resolve(process.cwd(), '../docs/evidence');

export async function login(page: Page, userCode: string) {
  await page.context().clearCookies();
  await page.goto('/login');
  await page.locator('#userCode').fill(userCode);
  await page.locator('#password').fill(PASSWORD);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page).not.toHaveURL(/\/login/);
}

export async function shot(page: Page, name: string) {
  await page.waitForLoadState('networkidle');
  await page.screenshot({ path: path.join(EVIDENCE, `${name}.png`), fullPage: false });
}
