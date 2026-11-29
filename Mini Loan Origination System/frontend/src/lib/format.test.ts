import { describe, expect, it } from 'vitest';
import { compareDecimal, formatAmountInput, formatDate, formatDateTime, formatIndian, percent, rupees, rupeesCompact, sumDecimals } from './format';

describe('formatIndian', () => {
  it.each([
    ['0', '0.00'],
    ['999.99', '999.99'],
    ['1000', '1,000.00'],
    ['100000', '1,00,000.00'],
    ['1234567.89', '12,34,567.89'],
    ['8884.88', '8,884.88'],
    ['123456789', '12,34,56,789.00'],
    ['-100000', '-1,00,000.00'],
    ['0.005', '0.01'],
    ['999.995', '1,000.00'],
    ['99999.999', '1,00,000.00'],
  ])('%s -> %s', (input, expected) => {
    expect(formatIndian(input)).toBe(expected);
  });

  it('prefixes rupee and formats percent', () => {
    expect(rupees('100000.00')).toBe('₹ 1,00,000.00');
    expect(percent('46.2829')).toBe('46.28%');
    expect(rupeesCompact('1250000')).toBe('₹ 12.5 L');
    expect(rupeesCompact('25000000')).toBe('₹ 2.5 Cr');
  });
});

describe('decimal helpers', () => {
  it('compares and sums exactly', () => {
    expect(compareDecimal('50.0000333', '50')).toBe(1);
    expect(compareDecimal('50.00', '50')).toBe(0);
    expect(sumDecimals(['0.10', '0.20'])).toBe('0.30');
    expect(sumDecimals(['100000.00', '8884.88', '-0.88'])).toBe('108884.00');
  });

  it('formats amounts while typing', () => {
    expect(formatAmountInput('100000')).toEqual({ display: '1,00,000', raw: '100000' });
    expect(formatAmountInput('1,50,000.505')).toEqual({ display: '1,50,000.50', raw: '150000.50' });
    expect(formatAmountInput('abc')).toEqual({ display: '', raw: '' });
  });
});

describe('dates', () => {
  it('formats business dates and times', () => {
    expect(formatDate('2026-11-26')).toBe('26 Nov 2026');
    expect(formatDateTime('2026-11-26T14:05:00')).toBe('26 Nov 2026, 14:05 IST');
  });
});
