import { beforeEach, describe, expect, test, vi } from 'vitest'

/**
 * Allarmi esatti dei promemoria locali (app Android).
 *
 * Qui si verifica il PONTE verso il plugin, non il calcolo degli orari (quello
 * sta in `localReminders.spec.ts`). Le due cose che non devono rompersi:
 *
 *  1. con il consenso di Android i promemoria partono come allarmi esatti;
 *  2. senza consenso si ripiega sugli inesatti e la schermata di sistema
 *     "Sveglie e promemoria" NON si apre da sola: lo scheduling gira a ogni
 *     avvio dell'app, e aprirla lì vorrebbe dire interrompere l'utente a ogni
 *     lancio.
 *
 * `vi.hoisted`: le factory di `vi.mock` vengono issate in cima al file, quindi
 * gli oggetti che usano devono esistere prima degli import.
 */

const plugin = vi.hoisted(() => ({
  checkPermissions: vi.fn(),
  requestPermissions: vi.fn(),
  checkExactNotificationSetting: vi.fn(),
  changeExactNotificationSetting: vi.fn(),
  createChannel: vi.fn(),
  getPending: vi.fn(),
  cancel: vi.fn(),
  schedule: vi.fn()
}))

const platform = vi.hoisted(() => ({ native: true, name: 'android' }))

vi.mock('@capacitor/core', () => ({
  Capacitor: {
    isNativePlatform: () => platform.native,
    getPlatform: () => platform.name
  }
}))

vi.mock('@capacitor/local-notifications', () => ({ LocalNotifications: plugin }))

import {
  canUseExactReminders,
  requestExactReminders,
  scheduleLocalReminders,
  scheduleTestLocalReminder
} from '@/composables/useLocalReminders'

const hourly = { intervalMinutes: 60, quietHoursStart: null, quietHoursEnd: null }
const noon = new Date(2026, 2, 1, 12, 0, 0, 0)

/** I flag `isExactNotification` passati all'ultima `schedule()`. */
const scheduledExactFlags = (): boolean[] =>
    plugin.schedule.mock.calls[plugin.schedule.mock.calls.length - 1][0].notifications
        .map((item: { isExactNotification: boolean }) => item.isExactNotification)

beforeEach(() => {
  vi.clearAllMocks()
  platform.native = true
  platform.name = 'android'
  plugin.checkPermissions.mockResolvedValue({ display: 'granted' })
  plugin.createChannel.mockResolvedValue(undefined)
  plugin.getPending.mockResolvedValue({ notifications: [] })
  plugin.schedule.mockResolvedValue({ notifications: [] })
  plugin.checkExactNotificationSetting.mockResolvedValue({ exact_alarm: 'granted' })
})

describe('scheduleLocalReminders - allarmi esatti', () => {
  test('con il consenso di Android tutti i promemoria sono esatti', async () => {
    const count = await scheduleLocalReminders(hourly, noon, { horizonHours: 3 })

    expect(count).toBe(3)
    expect(scheduledExactFlags()).toEqual([true, true, true])
  })

  test('senza consenso ripiega sugli inesatti e non apre la schermata di sistema', async () => {
    plugin.checkExactNotificationSetting.mockResolvedValue({ exact_alarm: 'denied' })

    const count = await scheduleLocalReminders(hourly, noon, { horizonHours: 3 })

    expect(count).toBe(3)
    expect(scheduledExactFlags()).toEqual([false, false, false])
    expect(plugin.changeExactNotificationSetting).not.toHaveBeenCalled()
  })

  test('se lo stato non si riesce a leggere, i promemoria partono comunque (inesatti)', async () => {
    plugin.checkExactNotificationSetting.mockRejectedValue(new Error('bridge non disponibile'))

    const count = await scheduleLocalReminders(hourly, noon, { horizonHours: 2 })

    expect(count).toBe(2)
    expect(scheduledExactFlags()).toEqual([false, false])
  })

  test('la notifica di prova segue la stessa regola', async () => {
    plugin.checkExactNotificationSetting.mockResolvedValue({ exact_alarm: 'denied' })

    expect(await scheduleTestLocalReminder(1)).toBe(true)
    expect(scheduledExactFlags()).toEqual([false])
    expect(plugin.changeExactNotificationSetting).not.toHaveBeenCalled()
  })
})

describe('requestExactReminders', () => {
  test('consenso già presente: nessuna schermata di sistema', async () => {
    expect(await requestExactReminders()).toBe(true)
    expect(plugin.changeExactNotificationSetting).not.toHaveBeenCalled()
  })

  test('consenso mancante: apre la schermata e riporta la scelta dell\'utente', async () => {
    plugin.checkExactNotificationSetting.mockResolvedValue({ exact_alarm: 'denied' })
    plugin.changeExactNotificationSetting.mockResolvedValue({ exact_alarm: 'granted' })

    expect(await requestExactReminders()).toBe(true)
    expect(plugin.changeExactNotificationSetting).toHaveBeenCalledTimes(1)
  })

  test('l\'utente torna indietro senza concederlo', async () => {
    plugin.checkExactNotificationSetting.mockResolvedValue({ exact_alarm: 'denied' })
    plugin.changeExactNotificationSetting.mockResolvedValue({ exact_alarm: 'denied' })

    expect(await requestExactReminders()).toBe(false)
  })
})

describe('canUseExactReminders - altre piattaforme', () => {
  test('su iOS non c\'è nulla da autorizzare', async () => {
    platform.name = 'ios'

    expect(await canUseExactReminders()).toBe(true)
    expect(plugin.checkExactNotificationSetting).not.toHaveBeenCalled()
  })

  test('sul web è un no-op: nessuna chiamata al plugin', async () => {
    platform.native = false
    platform.name = 'web'

    expect(await canUseExactReminders()).toBe(false)
    expect(await requestExactReminders()).toBe(false)
    expect(plugin.checkExactNotificationSetting).not.toHaveBeenCalled()
    expect(plugin.changeExactNotificationSetting).not.toHaveBeenCalled()
  })
})
