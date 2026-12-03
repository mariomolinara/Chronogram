import { describe, expect, test } from 'vitest'
import {
  addDays,
  addMinutesToTime,
  computeSpan,
  dateOf,
  endsOnLaterDay,
  formatDuration,
  formatTimeRange,
  isFutureDate,
  isValidDate,
  isValidTime,
  minutesBetween,
  suggestedStartTime,
  timeOf,
  todayIso
} from '@/composables/useActivityTime'

describe('computeSpan - stesso giorno', () => {
  test('calcola la durata e i date-time da inviare', () => {
    expect(computeSpan('2026-12-03', '10:00', '11:30')).toEqual({
      ok: true,
      startTime: '2026-12-03T10:00:00',
      endTime: '2026-12-03T11:30:00',
      durationMins: 90,
      endsNextDay: false
    })
  })

  test('un minuto di attività è ammesso', () => {
    const span = computeSpan('2026-12-03', '09:59', '10:00')
    expect(span.ok && span.durationMins).toBe(1)
  })
})

describe('computeSpan - a cavallo della mezzanotte', () => {
  test('una fine precedente all\'inizio cade il giorno dopo (sonno 23:00–07:00)', () => {
    expect(computeSpan('2026-12-03', '23:00', '07:00')).toEqual({
      ok: true,
      startTime: '2026-12-03T23:00:00',
      endTime: '2026-12-04T07:00:00',
      durationMins: 480,
      endsNextDay: true
    })
  })

  test('il cambio di mese e di anno è gestito', () => {
    const span = computeSpan('2026-12-31', '22:30', '00:15')
    expect(span).toMatchObject({ ok: true, endTime: '2027-01-01T00:15:00', durationMins: 105 })
  })

  test('fine uguale all\'inizio è rifiutata, non diventa 24 ore', () => {
    expect(computeSpan('2026-12-03', '08:00', '08:00')).toEqual({ ok: false, reason: 'zeroLength' })
  })
})

describe('computeSpan - input incompleti o non validi', () => {
  test('manca un campo', () => {
    expect(computeSpan('2026-12-03', '10:00', '')).toEqual({ ok: false, reason: 'incomplete' })
    expect(computeSpan('', '10:00', '11:00')).toEqual({ ok: false, reason: 'incomplete' })
    expect(computeSpan('2026-12-03', null, '11:00')).toEqual({ ok: false, reason: 'incomplete' })
  })

  test('formati non validi', () => {
    expect(computeSpan('2026-02-30', '10:00', '11:00')).toEqual({ ok: false, reason: 'invalid' })
    expect(computeSpan('2026-12-03', '24:00', '11:00')).toEqual({ ok: false, reason: 'invalid' })
    expect(computeSpan('2026-12-03', '10:00', '9:5')).toEqual({ ok: false, reason: 'invalid' })
  })
})

describe('minutesBetween - limite delle 24 ore', () => {
  test('accetta fino a 24 ore esatte', () => {
    expect(minutesBetween('2026-12-03T10:00:00', '2026-12-03T11:00:00')).toBe(60)
    expect(minutesBetween('2026-12-03T10:00:00', '2026-12-04T10:00:00')).toBe(1440)
  })

  test('rifiuta oltre le 24 ore, fine non successiva e valori non validi', () => {
    expect(minutesBetween('2026-12-03T10:00:00', '2026-12-04T10:01:00')).toBeNull()
    expect(minutesBetween('2026-12-03T10:00:00', '2026-12-03T10:00:00')).toBeNull()
    expect(minutesBetween('2026-12-03T10:00:00', '2026-12-03T09:00:00')).toBeNull()
    expect(minutesBetween('garbage', '2026-12-03T09:00:00')).toBeNull()
  })
})

describe('formattazione', () => {
  test('formatDuration', () => {
    expect(formatDuration(45)).toBe('45 min')
    expect(formatDuration(60)).toBe('1 h')
    expect(formatDuration(90)).toBe('1 h 30 min')
    expect(formatDuration(1440)).toBe('24 h')
    expect(formatDuration(0)).toBe('0 min')
    expect(formatDuration(null)).toBe('')
    expect(formatDuration(-5)).toBe('')
  })

  test('formatTimeRange e marcatore del giorno dopo', () => {
    expect(formatTimeRange('2026-12-03T10:00:00', '2026-12-03T11:00:00')).toBe('10:00–11:00')
    expect(formatTimeRange(null, '2026-12-03T11:00:00')).toBe('')
    expect(endsOnLaterDay('2026-12-03T23:00:00', '2026-12-04T07:00:00')).toBe(true)
    expect(endsOnLaterDay('2026-12-03T10:00:00', '2026-12-03T11:00:00')).toBe(false)
    expect(endsOnLaterDay(null, null)).toBe(false)
  })

  test('timeOf / dateOf leggono la stringa senza conversioni di fuso', () => {
    expect(timeOf('2026-12-03T23:45:00')).toBe('23:45')
    expect(timeOf('2026-12-03T23:45')).toBe('23:45')
    expect(timeOf('2026-12-03T23:45:12.123')).toBe('23:45')
    expect(dateOf('2026-12-03T23:45:00')).toBe('2026-12-03')
    expect(timeOf(null)).toBeNull()
  })
})

describe('date e orari', () => {
  test('todayIso usa i componenti locali', () => {
    expect(todayIso(new Date(2026, 11, 3, 23, 59))).toBe('2026-12-03')
  })

  test('addDays, isFutureDate, isValidDate, isValidTime', () => {
    expect(addDays('2026-12-03', -1)).toBe('2026-12-02')
    expect(addDays('2026-03-01', -1)).toBe('2026-02-28')
    expect(isFutureDate('2026-12-04', '2026-12-03')).toBe(true)
    expect(isFutureDate('2026-12-03', '2026-12-03')).toBe(false)
    expect(isValidDate('2028-02-29')).toBe(true)
    expect(isValidDate('2026-02-29')).toBe(false)
    expect(isValidTime('00:00')).toBe(true)
    expect(isValidTime('23:59')).toBe(true)
    expect(isValidTime('7:30')).toBe(false)
  })

  test('addMinutesToTime gira sulla mezzanotte', () => {
    expect(addMinutesToTime('10:00', 90)).toBe('11:30')
    expect(addMinutesToTime('23:30', 90)).toBe('01:00')
    expect(addMinutesToTime('bad', 90)).toBeNull()
  })
})

describe('suggestedStartTime', () => {
  test('propone la fine più tarda del giorno', () => {
    const list = [
      { endTime: '2026-12-03T09:00:00' },
      { endTime: '2026-12-03T12:30:00' },
      { endTime: null }
    ]
    expect(suggestedStartTime(list, '2026-12-03')).toBe('12:30')
  })

  test('considera il sonno iniziato il giorno prima', () => {
    expect(suggestedStartTime([{ endTime: '2026-12-03T07:00:00' }], '2026-12-03')).toBe('07:00')
  })

  test('nessuna proposta se l\'ultima attività sconfina nel giorno dopo o se mancano orari', () => {
    expect(suggestedStartTime([
      { endTime: '2026-12-03T20:00:00' },
      { endTime: '2026-12-04T07:00:00' }
    ], '2026-12-03')).toBeNull()
    expect(suggestedStartTime([{ endTime: null }], '2026-12-03')).toBeNull()
    expect(suggestedStartTime([], '2026-12-03')).toBeNull()
  })
})
