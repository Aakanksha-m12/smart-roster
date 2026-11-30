export function monthLabel(month: string): string {
  const [year, index] = month.split('-').map(Number)
  if (!year || !index) {
    return month
  }
  return new Date(Date.UTC(year, index - 1, 1)).toLocaleDateString(undefined, {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  })
}

export function formatDateTime(value: string | undefined): string {
  if (!value) {
    return '—'
  }
  const parsed = new Date(value)
  return Number.isNaN(parsed.getTime()) ? value : parsed.toLocaleString()
}

export function formatDay(value: string | undefined): string {
  if (!value) {
    return '—'
  }
  const parsed = new Date(`${value}T00:00:00Z`)
  if (Number.isNaN(parsed.getTime())) {
    return value
  }
  return parsed.toLocaleDateString(undefined, {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    timeZone: 'UTC',
  })
}

export function formatRange(from: string | undefined, to: string | undefined): string {
  if (!from && !to) {
    return '—'
  }
  if (from && to && from !== to) {
    return `${formatDay(from)} → ${formatDay(to)}`
  }
  return formatDay(from ?? to)
}

export function titleCase(value: string): string {
  return value
    .toLowerCase()
    .split('_')
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(' ')
}
