import { computed, nextTick, onScopeDispose, reactive, ref, watch } from 'vue';
import { api, apiErrorMessage } from '@/composables/useApi';

/**
 * Consultazione dei dati raccolti da parte del ricercatore: filtri, ordinamento
 * e paginazione lato server su `GET /api/admin/activities`, più l'export CSV con
 * gli stessi filtri.
 *
 * Come `useAdminUsers` è un composable e non uno store: lo stato vive quanto la
 * pagina e si testa senza montarla.
 */

/** Una riga della tabella. I partecipanti compaiono solo come `userId` (pseudonimi). */
export interface AdminActivity {
    activityId: number;
    userId: number;
    /** `YYYY-MM-DD` */
    activityDate: string;
    /** Date-time locali, null sulle attività legacy. */
    startTime: string | null;
    endTime: string | null;
    durationMins: number | null;
    activityTypeId: number;
    activityTypeName: string;
    name: string | null;
    details: string | null;
    recurrence: 'R' | 'E' | null;
    pleasantness: number | null;
    location: string | null;
    /** Decimale come stringa, null se assente. */
    costEuro: string | null;
    /** Ora del server, senza fuso. */
    createdAt: string | null;
    /** Zona IANA del dispositivo del partecipante; null sulle attività precedenti. */
    timeZone: string | null;
    /** `createdAt` come istante assoluto (`...Z`). */
    createdAtUtc: string | null;
    /** `createdAt` sull'orologio del partecipante; null se `timeZone` manca. */
    createdAtLocal: string | null;
}

/** Totali sull'INTERO insieme filtrato, non sulla pagina. */
export interface AdminActivitiesSummary {
    totalActivities: number;
    participants: number;
    totalMinutes: number;
    totalCostEuro: string | null;
    averagePleasantness: number | null;
}

export interface AdminActivitiesPage {
    items: AdminActivity[];
    page: number;
    size: number;
    totalItems: number;
    totalPages: number;
    summary: AdminActivitiesSummary;
}

export interface FilterParticipant {
    userId: number;
    activityCount: number;
}

export interface FilterActivityType {
    activityTypeId: number;
    name: string;
}

export interface AdminActivityFilterOptions {
    participants: FilterParticipant[];
    activityTypes: FilterActivityType[];
}

/** Campi ordinabili ammessi dal backend. */
export type SortField =
    | 'activityDate'
    | 'startTime'
    | 'userId'
    | 'activityType'
    | 'durationMins'
    | 'pleasantness'
    | 'costEuro'
    | 'createdAt';

export type SortDir = 'asc' | 'desc';

/**
 * Filtri come li tiene la UI. Numeri e date vuoti sono `null`/stringa vuota:
 * `buildFilterParams` li omette dalla richiesta.
 */
export interface AdminActivityFilters {
    userId: number | null;
    /** `YYYY-MM-DD`, inclusivo */
    from: string;
    to: string;
    activityTypeId: number | null;
    pleasantnessMin: number | null;
    pleasantnessMax: number | null;
    /** Testo digitato: accetta anche la virgola decimale. */
    costMin: string;
    costMax: string;
    /** Ricerca libera su nome e dettagli. */
    q: string;
}

/** Parametri effettivamente inviati: solo i filtri valorizzati. */
export type FilterParams = Partial<Record<keyof AdminActivityFilters, string | number>>;

export interface QueryParams extends FilterParams {
    sort: SortField;
    dir: SortDir;
    page: number;
    size: number;
}

interface ApiEnvelope<T> {
    success: boolean;
    message: string;
    data?: T;
}

export const ACTIVITIES_ENDPOINT = '/api/admin/activities';
export const FILTERS_ENDPOINT = '/api/admin/activities/filters';
export const EXPORT_ENDPOINT = '/api/admin/export/activities.csv';

export const PAGE_SIZE_OPTIONS = [25, 50, 100, 200] as const;
export const DEFAULT_PAGE_SIZE = 50;
export const DEFAULT_SORT: SortField = 'activityDate';
export const DEFAULT_DIR: SortDir = 'desc';
const DEFAULT_FILTER_DEBOUNCE_MS = 350;

export const emptyFilters = (): AdminActivityFilters => ({
    userId: null,
    from: '',
    to: '',
    activityTypeId: null,
    pleasantnessMin: null,
    pleasantnessMax: null,
    costMin: '',
    costMax: '',
    q: ''
});

const EMPTY_SUMMARY: AdminActivitiesSummary = {
    totalActivities: 0,
    participants: 0,
    totalMinutes: 0,
    totalCostEuro: null,
    averagePleasantness: null
};

/** "12,50" -> "12.5"; testo non numerico -> null (il filtro viene ignorato). */
export function normalizeCost(value: string | null | undefined): string | null {
    const cleaned = (value ?? '').trim().replace(',', '.');
    if (!cleaned) return null;
    const parsed = Number(cleaned);
    return Number.isFinite(parsed) && parsed >= 0 ? String(parsed) : null;
}

const isNumber = (value: unknown): value is number =>
    typeof value === 'number' && Number.isFinite(value);

/**
 * Filtri -> query string. Ogni filtro vuoto è OMESSO, non inviato vuoto: il
 * backend tratta un parametro presente come vincolo, e `?userId=` romperebbe la
 * conversione a numero. Lo zero, invece, è un valore vero (piacevolezza 0,
 * costo 0) e resta.
 */
export function buildFilterParams(filters: AdminActivityFilters): FilterParams {
    const params: FilterParams = {};
    // `ion-input` svuotato può emettere null invece di stringa vuota.
    const text = (value: string | null | undefined): string => (value ?? '').trim();

    if (isNumber(filters.userId)) params.userId = filters.userId;
    if (text(filters.from)) params.from = text(filters.from);
    if (text(filters.to)) params.to = text(filters.to);
    if (isNumber(filters.activityTypeId)) params.activityTypeId = filters.activityTypeId;
    if (isNumber(filters.pleasantnessMin)) params.pleasantnessMin = filters.pleasantnessMin;
    if (isNumber(filters.pleasantnessMax)) params.pleasantnessMax = filters.pleasantnessMax;

    const costMin = normalizeCost(filters.costMin);
    if (costMin !== null) params.costMin = costMin;
    const costMax = normalizeCost(filters.costMax);
    if (costMax !== null) params.costMax = costMax;

    const q = text(filters.q);
    if (q) params.q = q;

    return params;
}

export function buildQueryParams(
    filters: AdminActivityFilters,
    sort: SortField,
    dir: SortDir,
    page: number,
    size: number
): QueryParams {
    return { ...buildFilterParams(filters), sort, dir, page, size };
}

/**
 * Direzione iniziale quando si sceglie una nuova colonna: sui valori dove "di
 * più" è la domanda tipica (date, durate, costi, piacevolezza) si parte dal
 * più alto; su partecipante e categoria, che si scorrono come un elenco,
 * dall'inizio.
 */
export function defaultDirFor(field: SortField): SortDir {
    return field === 'userId' || field === 'activityType' ? 'asc' : 'desc';
}

/** Stessa colonna -> inverte; colonna nuova -> sua direzione predefinita. */
export function nextSort(
    current: { sort: SortField; dir: SortDir },
    field: SortField
): { sort: SortField; dir: SortDir } {
    if (current.sort === field) {
        return { sort: field, dir: current.dir === 'asc' ? 'desc' : 'asc' };
    }
    return { sort: field, dir: defaultDirFor(field) };
}

export interface UseAdminActivitiesOptions {
    pageSize?: number;
    /** Attesa tra l'ultima modifica di un filtro e la richiesta. */
    filterDebounceMs?: number;
}

export function useAdminActivities(options: UseAdminActivitiesOptions = {}) {
    const debounceMs = options.filterDebounceMs ?? DEFAULT_FILTER_DEBOUNCE_MS;

    const filters = reactive<AdminActivityFilters>(emptyFilters());
    const sort = ref<SortField>(DEFAULT_SORT);
    const dir = ref<SortDir>(DEFAULT_DIR);
    const page = ref(0);
    const size = ref(options.pageSize ?? DEFAULT_PAGE_SIZE);

    const items = ref<AdminActivity[]>([]);
    const summary = ref<AdminActivitiesSummary>({ ...EMPTY_SUMMARY });
    const totalItems = ref(0);
    const totalPages = ref(0);

    const loading = ref(false);
    const error = ref<string | null>(null);
    /** Il primo caricamento distingue "nessun dato ancora" da "nessun risultato". */
    const loaded = ref(false);

    const filterOptions = ref<AdminActivityFilterOptions>({ participants: [], activityTypes: [] });

    /** Parametri dei soli filtri, condivisi da lista ed export. */
    const filterParams = computed(() => buildFilterParams(filters));
    const hasActiveFilters = computed(() => Object.keys(filterParams.value).length > 0);

    /** Vedi `useAdminUsers`: le risposte superate da una richiesta più recente si scartano. */
    let requestToken = 0;
    let filterTimer: ReturnType<typeof setTimeout> | null = null;
    /**
     * Le modifiche ai filtri fatte dal codice (reset) non devono rimettere in
     * coda un caricamento ritardato: quello parte subito.
     */
    let suppressWatch = false;

    function cancelPendingFilter(): void {
        if (filterTimer !== null) {
            clearTimeout(filterTimer);
            filterTimer = null;
        }
    }

    async function load(): Promise<void> {
        cancelPendingFilter();
        const token = ++requestToken;
        loading.value = true;
        error.value = null;

        try {
            const { data } = await api.get<ApiEnvelope<AdminActivitiesPage>>(ACTIVITIES_ENDPOINT, {
                params: buildQueryParams(filters, sort.value, dir.value, page.value, size.value)
            });
            if (!data?.data) {
                throw new Error(data?.message || 'Malformed response from the server.');
            }
            if (token !== requestToken) return;

            const result = data.data;
            items.value = result.items ?? [];
            summary.value = result.summary ?? { ...EMPTY_SUMMARY };
            totalItems.value = result.totalItems ?? 0;
            totalPages.value = result.totalPages ?? 0;
            page.value = result.page ?? page.value;
            loaded.value = true;
        } catch (err) {
            if (token !== requestToken) return;
            // Un 400 (es. "from" successivo a "to") porta il messaggio del server.
            error.value = apiErrorMessage(err, 'Could not load the activities. Please try again.');
            items.value = [];
        } finally {
            if (token === requestToken) loading.value = false;
        }
    }

    /** Opzioni dei filtri: un errore lascia i selettori vuoti, la pagina funziona. */
    async function loadFilterOptions(): Promise<void> {
        try {
            const { data } = await api.get<ApiEnvelope<AdminActivityFilterOptions>>(FILTERS_ENDPOINT);
            filterOptions.value = {
                participants: data?.data?.participants ?? [],
                activityTypes: data?.data?.activityTypes ?? []
            };
        } catch {
            filterOptions.value = { participants: [], activityTypes: [] };
        }
    }

    /**
     * Ogni modifica a un filtro torna alla prima pagina SUBITO (così la pagina
     * mostrata non resta fuori intervallo) e ricarica dopo il debounce: testo e
     * importi si digitano, e una richiesta per tasto sarebbe inutile.
     */
    watch(
        filters,
        () => {
            if (suppressWatch) return;
            page.value = 0;
            cancelPendingFilter();
            filterTimer = setTimeout(() => {
                filterTimer = null;
                void load();
            }, debounceMs);
        },
        { deep: true }
    );

    /** Applica subito i filtri in attesa (es. Invio nel campo di ricerca). */
    async function applyFiltersNow(): Promise<void> {
        page.value = 0;
        await load();
    }

    async function resetFilters(): Promise<void> {
        suppressWatch = true;
        Object.assign(filters, emptyFilters());
        // Il watcher `deep` è asincrono (flush 'pre'): si riabilita dopo che ha
        // visto la modifica, non prima.
        await nextTick();
        suppressWatch = false;
        page.value = 0;
        await load();
    }

    async function toggleSort(field: SortField): Promise<void> {
        const next = nextSort({ sort: sort.value, dir: dir.value }, field);
        sort.value = next.sort;
        dir.value = next.dir;
        page.value = 0;
        await load();
    }

    async function setPageSize(next: number): Promise<void> {
        if (!Number.isFinite(next) || next <= 0 || next === size.value) return;
        size.value = next;
        page.value = 0;
        await load();
    }

    async function goToPage(next: number): Promise<void> {
        const last = Math.max(totalPages.value - 1, 0);
        const target = Math.min(Math.max(next, 0), last);
        if (target === page.value) return;
        page.value = target;
        await load();
    }

    const nextPage = () => goToPage(page.value + 1);
    const previousPage = () => goToPage(page.value - 1);

    /** `aria-sort` della colonna, per le intestazioni della tabella. */
    function ariaSort(field: SortField): 'ascending' | 'descending' | 'none' {
        if (sort.value !== field) return 'none';
        return dir.value === 'asc' ? 'ascending' : 'descending';
    }

    /** CSV con i soli filtri attivi (niente ordinamento né paginazione). */
    async function fetchCsv(): Promise<Blob> {
        const response = await api.get(EXPORT_ENDPOINT, {
            params: filterParams.value,
            responseType: 'blob'
        });
        return new Blob([response.data], { type: 'text/csv;charset=utf-8' });
    }

    onScopeDispose(() => {
        cancelPendingFilter();
        requestToken++;
    });

    return {
        // stato
        filters,
        sort,
        dir,
        page,
        size,
        items,
        summary,
        totalItems,
        totalPages,
        loading,
        error,
        loaded,
        filterOptions,
        filterParams,
        hasActiveFilters,
        // azioni
        load,
        loadFilterOptions,
        applyFiltersNow,
        resetFilters,
        toggleSort,
        setPageSize,
        goToPage,
        nextPage,
        previousPage,
        ariaSort,
        fetchCsv
    };
}
