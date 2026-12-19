import { test } from 'node:test'
import { strict as assert } from 'node:assert'
import { calendar, shanghaiDay } from '../src/calendar.ts'

test('Shanghai midnight', () => {
  assert.equal(shanghaiDay(new Date('2026-12-31T16:00:00Z')), '2027-01-01')
})
test('leap year and Monday-based week', () => {
  const feb = calendar('2024-02')
  assert.equal(feb.offset, 3)
  assert.equal(feb.to, '2024-02-29')
})
test('month navigation', () => {
  assert.equal(calendar('2026-01', -1).from, '2025-12-01')
  assert.equal(calendar('2026-12', 1).to, '2027-01-31')
})
