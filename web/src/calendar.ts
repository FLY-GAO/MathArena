export function shanghaiDay(date = new Date()) {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(date)
}

export function calendar(month: string, shift = 0) {
  const [year, number] = month.split('-').map(Number)
  const first = new Date(Date.UTC(year, number - 1 + shift, 1))
  const prefix = first.toISOString().slice(0,7)
  const last = new Date(Date.UTC(year, number + shift, 0)).getUTCDate()
  return {
    month: prefix,
    from: prefix + '-01',
    to: prefix + '-' + last,
    offset: (first.getUTCDay() + 6) % 7,
    days: Array.from({length:last}, (_, i) => prefix + '-' + String(i+1).padStart(2, '0'))
  }
}
