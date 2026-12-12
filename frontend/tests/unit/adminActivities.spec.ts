import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import { effectScope, nextTick } from 'vue'

const { get } = vi.hoisted(() => ({ get: vi.fn() }))

vi.mock('@/composables/useApi', async () => {
  const actual = await vi.importActual<typeof import('@/composables/useApi')>('@/composables/useApi')
  return { ...actual, api: { get } }
})

import {
  buildFilterParams,
  buildQueryParams,
  emptyFilters,
  nextSort,
  normalizeCost,
  useAdminActivities,
  type AdminActivitiesPage,
  type AdminActivity
} from '@/composables/useAdminActivities'

const DEBOUNCE_MS = 200

function row(overrides: Partial<AdminActivity> = {}): AdminActivity {
  return {
    activityId: 1,
    userId: 12,
    activityDate: '2026-12-03',
    startTime: '2026-12-03T10:00:00',
    endTime: '2026-12-03T11:00:00',
    durationMins: 60,
    activityTypeId: 3,
    activityTypeName: 'Work',
    name: 'Coding',
    details: null,
    recurrence: 'R',
    pleasantness: 1,
    location: 'work',
    costEuro: null,
    createdAt: '2026-12-03T11:02:00',
    timeZone: 'Europe/Rome',
    createdAtUtc: '2026-12-03T10:02:00Z',
    createdAtLocal: '2026-12-03T11:02:00',
    ...overrides
  }
}

function pageOf(overrides: Partial<AdminActivitiesPage> = {}): AdminActivitiesPage {
  return {
    items: [row()],
    page: 0,
    size: 50,
    totalItems: 1,
    totalPages: 1,
    summary: {
      totalActivities: 1,
      participants: 1,
      totalMinutes: 60,
      totalCostEuro: null,
      averagePleasantness: 1
    },
    ...overrides
  }
}

const envelope = <T>(data: T) => ({ data: { success: true, message: 'ok', data } })
const lastParams = () => get.mock.calls[get.mock.calls.length - 1][1].params

let scopes: Array<ReturnType<typeof effectScope>> = []

function create() {
  const scope = effectScope()
  const store = scope.run(() => useAdminActivities({ filterDebounceMs: DEBOUNCE_MS }))!
  scopes.push(scope)
  return store
}

beforeEach(() => {
  get.mockReset()
  scopes = []
})

afterEach(() => {
  scopes.forEach((scope) => scope.stop())
  vi.useRealTimers()
})

describe('buildFilterParams', () => {
  test('senza filtri non invia nulla', () => {
    expect(buildFilterParams(emptyFilters())).toEqual({})
  })

  test('omette i filtri vuoti e tiene quelli valorizzati, zero compreso', () => {
    const params = buildFilterParams({
      ...emptyFilters(),
      userId: 12,
      from: '2026-11-01',
      to: '',
      pleasantnessMin: 0,
      pleasantnessMax: null,
      costMin: '0',
      costMax: '  ',
      q: '  gym  '
    })
    expect(params).toEqual({
      userId: 12,
      from: '2026-11-01',
      pleasantnessMin: 0,
      costMin: '0',
      q: 'gym'
    })
  })

  test('tollera i null che ion-input emette quando un campo viene svuotato', () => {
    const cleared = { ...emptyFilters(), from: null, costMin: null, q: null } as unknown as ReturnType<typeof emptyFilters>
    expect(buildFilterParams(cleared)).toEqual({})
  })

  test('normalizza la virgola decimale e ignora importi non numerici', () => {
    expect(normalizeCost('12,50')).toBe('12.5')
    expect(normalizeCost('abc')).toBeNull()
    expect(normalizeCost('-3')).toBeNull()
    expect(buildFilterParams({ ...emptyFilters(), costMin: '12,5', costMax: 'x' }))
      .toEqual({ costMin: '12.5' })
  })

  test('buildQueryParams aggiunge ordinamento e paginazione', () => {
    expect(buildQueryParams({ ...emptyFilters(), activityTypeId: 4 }, 'startTime', 'asc', 2, 100))
      .toEqual({ activityTypeId: 4, sort: 'startTime', dir: 'asc', page: 2, size: 100 })
  })
})

describe('ordinamento', () => {
  test('stessa colonna inverte la direzione', () => {
    expect(nextSort({ sort: 'activityDate', dir: 'desc' }, 'activityDate'))
      .toEqual({ sort: 'activityDate', dir: 'asc' })
    expect(nextSort({ sort: 'activityDate', dir: 'asc' }, 'activityDate'))
      .toEqual({ sort: 'activityDate', dir: 'desc' })
  })

  test('colonna nuova parte dalla sua direzione predefinita', () => {
    expect(nextSort({ sort: 'activityDate', dir: 'asc' }, 'durationMins'))
      .toEqual({ sort: 'durationMins', dir: 'desc' })
    expect(nextSort({ sort: 'activityDate', dir: 'desc' }, 'userId'))
      .toEqual({ sort: 'userId', dir: 'asc' })
  })

  test('toggleSort ricarica dalla prima pagina e aggiorna aria-sort', async () => {
    get.mockResolvedValue(envelope(pageOf({ totalPages: 5, totalItems: 250 })))
    const store = create()
    await store.load()
    await store.goToPage(3)
    expect(lastParams().page).toBe(3)

    await store.toggleSort('pleasantness')

    expect(lastParams()).toMatchObject({ sort: 'pleasantness', dir: 'desc', page: 0 })
    expect(store.ariaSort('pleasantness')).toBe('descending')
    expect(store.ariaSort('activityDate')).toBe('none')

    await store.toggleSort('pleasantness')
    expect(lastParams()).toMatchObject({ sort: 'pleasantness', dir: 'asc' })
    expect(store.ariaSort('pleasantness')).toBe('ascending')
  })
})

describe('useAdminActivities - caricamento', () => {
  test('prima richiesta: ordinamento e pagina predefiniti, nessun filtro', async () => {
    get.mockResolvedValue(envelope(pageOf()))
    const store = create()

    await store.load()

    expect(get.mock.calls[0][0]).toBe('/api/admin/activities')
    expect(lastParams()).toEqual({ sort: 'activityDate', dir: 'desc', page: 0, size: 50 })
    expect(store.items.value).toHaveLength(1)
    expect(store.summary.value.totalMinutes).toBe(60)
    expect(store.loaded.value).toBe(true)
  })

  test('errore con messaggio del server, poi retry riuscito', async () => {
    get.mockRejectedValueOnce({ response: { data: { message: '"from" must not be after "to"' } } })
    const store = create()

    await store.load()
    expect(store.error.value).toBe('"from" must not be after "to"')
    expect(store.items.value).toEqual([])

    get.mockResolvedValueOnce(envelope(pageOf()))
    await store.load()
    expect(store.error.value).toBeNull()
  })

  test('scarta le risposte superate', async () => {
    let resolveFirst: (value: unknown) => void = () => undefined
    get.mockImplementationOnce(() => new Promise((resolve) => { resolveFirst = resolve }))
    get.mockResolvedValueOnce(envelope(pageOf({ items: [row({ activityId: 99 })] })))
    const store = create()

    const first = store.load()
    await store.load()
    resolveFirst(envelope(pageOf({ items: [row({ activityId: 1 })] })))
    await first

    expect(store.items.value[0].activityId).toBe(99)
  })
})

describe('useAdminActivities - filtri', () => {
  test('cambiare un filtro torna subito a pagina 0 e ricarica dopo il debounce', async () => {
    vi.useFakeTimers()
    // Il server risponde con la pagina richiesta.
    get.mockImplementation((_url: string, config: { params: { page: number } }) =>
      Promise.resolve(envelope(pageOf({ page: config.params.page, totalPages: 4, totalItems: 200 }))))
    const store = create()
    await store.load()
    await store.goToPage(2)
    expect(store.page.value).toBe(2)
    const callsBefore = get.mock.calls.length

    store.filters.userId = 12
    await nextTick()
    expect(store.page.value).toBe(0)
    expect(get.mock.calls.length).toBe(callsBefore)

    store.filters.q = 'gym'
    await nextTick()
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS)

    // Due modifiche ravvicinate -> una sola richiesta.
    expect(get.mock.calls.length).toBe(callsBefore + 1)
    expect(lastParams()).toEqual({
      userId: 12, q: 'gym', sort: 'activityDate', dir: 'desc', page: 0, size: 50
    })
    expect(store.hasActiveFilters.value).toBe(true)
  })

  test('resetFilters svuota i filtri e ricarica subito, una volta sola', async () => {
    vi.useFakeTimers()
    get.mockResolvedValue(envelope(pageOf()))
    const store = create()
    store.filters.activityTypeId = 4
    store.filters.from = '2026-11-01'
    await nextTick()
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS)
    const callsBefore = get.mock.calls.length

    await store.resetFilters()
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS * 2)

    expect(get.mock.calls.length).toBe(callsBefore + 1)
    expect(lastParams()).toEqual({ sort: 'activityDate', dir: 'desc', page: 0, size: 50 })
    expect(store.hasActiveFilters.value).toBe(false)
  })

  test('setPageSize torna alla prima pagina', async () => {
    get.mockResolvedValue(envelope(pageOf({ totalPages: 3, totalItems: 120 })))
    const store = create()
    await store.load()
    await store.goToPage(2)

    await store.setPageSize(100)

    expect(lastParams()).toMatchObject({ page: 0, size: 100 })
  })

  test('export CSV: solo i parametri dei filtri, niente sort/page/size', async () => {
    get.mockResolvedValue({ data: 'a,b\n1,2\n' })
    const store = create()
    store.filters.userId = 7
    store.filters.pleasantnessMax = -1

    const blob = await store.fetchCsv()

    expect(get).toHaveBeenCalledWith('/api/admin/export/activities.csv', {
      params: { userId: 7, pleasantnessMax: -1 },
      responseType: 'blob'
    })
    expect(blob).toBeInstanceOf(Blob)
  })

  test('opzioni dei filtri: un errore lascia elenchi vuoti senza propagarsi', async () => {
    get.mockRejectedValueOnce(new Error('down'))
    const store = create()

    await store.loadFilterOptions()

    expect(store.filterOptions.value).toEqual({ participants: [], activityTypes: [] })

    get.mockResolvedValueOnce(envelope({
      participants: [{ userId: 12, activityCount: 34 }],
      activityTypes: [{ activityTypeId: 3, name: 'Work' }]
    }))
    await store.loadFilterOptions()
    expect(store.filterOptions.value.participants[0]).toEqual({ userId: 12, activityCount: 34 })
  })
})
