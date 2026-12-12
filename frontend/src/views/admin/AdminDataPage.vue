<template>
  <ion-page>
    <ion-header translucent>
      <ion-toolbar color="dark">
        <ion-buttons slot="start">
          <ion-button class="tap-target" aria-label="Back to the dashboard" @click="goToDashboard">
            <ion-icon slot="icon-only" :icon="arrowBackOutline" class="back-icon" />
          </ion-button>
        </ion-buttons>
        <ion-title class="ion-text-center title-peach">Collected data</ion-title>
      </ion-toolbar>
    </ion-header>

    <ion-content :fullscreen="true" class="ion-padding content-safe-area">
      <div class="admin-container">

        <!-- ── Filtri ───────────────────────────────────────────────── -->
        <section class="glass-card panel" aria-labelledby="filters-heading">
          <div class="panel-head">
            <h2 id="filters-heading" class="section-title">
              <ion-icon :icon="filterOutline" aria-hidden="true" />
              Filters
            </h2>
            <ion-button
                fill="clear"
                size="small"
                class="reset-btn"
                :disabled="!hasActiveFilters"
                @click="resetFilters"
            >
              <ion-icon slot="start" :icon="refreshOutline" aria-hidden="true" />
              Reset filters
            </ion-button>
          </div>

          <ion-searchbar
              v-model="filters.q"
              class="searchbar"
              placeholder="Search in activity names and details"
              :debounce="0"
              inputmode="search"
              enterkeyhint="search"
              aria-label="Search in activity names and details"
              @keydown.enter="applyFiltersNow"
          />

          <div class="filter-grid">
            <ion-item class="glass-input filter-field">
              <ion-select
                  v-model="filters.userId"
                  label="Participant"
                  label-placement="stacked"
                  interface="popover"
                  :interface-options="selectOverlay"
                  placeholder="All participants"
              >
                <ion-select-option :value="null">All participants</ion-select-option>
                <ion-select-option
                    v-for="participant in filterOptions.participants"
                    :key="participant.userId"
                    :value="participant.userId"
                >
                  {{ participantLabel(participant) }}
                </ion-select-option>
              </ion-select>
            </ion-item>

            <ion-item class="glass-input filter-field">
              <ion-select
                  v-model="filters.activityTypeId"
                  label="Category"
                  label-placement="stacked"
                  interface="popover"
                  :interface-options="selectOverlay"
                  placeholder="All categories"
              >
                <ion-select-option :value="null">All categories</ion-select-option>
                <ion-select-option
                    v-for="type in filterOptions.activityTypes"
                    :key="type.activityTypeId"
                    :value="type.activityTypeId"
                >
                  {{ type.name }}
                </ion-select-option>
              </ion-select>
            </ion-item>

            <ion-item class="glass-input filter-field">
              <ion-input
                  v-model="filters.from"
                  type="date"
                  label="From"
                  label-placement="stacked"
                  :max="filters.to || undefined"
              />
            </ion-item>

            <ion-item class="glass-input filter-field">
              <ion-input
                  v-model="filters.to"
                  type="date"
                  label="To"
                  label-placement="stacked"
                  :min="filters.from || undefined"
              />
            </ion-item>

            <ion-item class="glass-input filter-field">
              <ion-select
                  v-model="filters.pleasantnessMin"
                  label="Pleasantness from"
                  label-placement="stacked"
                  interface="popover"
                  :interface-options="selectOverlay"
                  placeholder="Any"
              >
                <ion-select-option :value="null">Any</ion-select-option>
                <ion-select-option v-for="value in pleasantnessScale" :key="`min-${value}`" :value="value">
                  {{ formatPleasantness(value) }}
                </ion-select-option>
              </ion-select>
            </ion-item>

            <ion-item class="glass-input filter-field">
              <ion-select
                  v-model="filters.pleasantnessMax"
                  label="Pleasantness to"
                  label-placement="stacked"
                  interface="popover"
                  :interface-options="selectOverlay"
                  placeholder="Any"
              >
                <ion-select-option :value="null">Any</ion-select-option>
                <ion-select-option v-for="value in pleasantnessScale" :key="`max-${value}`" :value="value">
                  {{ formatPleasantness(value) }}
                </ion-select-option>
              </ion-select>
            </ion-item>

            <ion-item class="glass-input filter-field">
              <ion-input
                  v-model="filters.costMin"
                  type="text"
                  inputmode="decimal"
                  label="Cost from (€)"
                  label-placement="stacked"
                  placeholder="0"
              />
            </ion-item>

            <ion-item class="glass-input filter-field">
              <ion-input
                  v-model="filters.costMax"
                  type="text"
                  inputmode="decimal"
                  label="Cost to (€)"
                  label-placement="stacked"
                  placeholder="Any"
              />
            </ion-item>
          </div>
        </section>

        <!-- ── Riepilogo ────────────────────────────────────────────── -->
        <!-- Totali sull'intero insieme filtrato, non sulla sola pagina. -->
        <section aria-labelledby="summary-heading">
          <h2 id="summary-heading" class="section-title">
            Summary
            <span class="section-subtitle">
              {{ hasActiveFilters ? 'activities matching the filters' : 'all activities' }}
            </span>
          </h2>
          <div class="metric-grid" :class="{ 'is-stale': loading }">
            <article class="glass-card metric">
              <p class="metric-value">{{ summary.totalActivities }}</p>
              <p class="metric-label">Activities</p>
            </article>
            <article class="glass-card metric">
              <p class="metric-value">{{ summary.participants }}</p>
              <p class="metric-label">Participants</p>
            </article>
            <article class="glass-card metric">
              <p class="metric-value">{{ formatTotalTime(summary.totalMinutes) }}</p>
              <p class="metric-label">Total time</p>
            </article>
            <article class="glass-card metric">
              <p class="metric-value">{{ formatCost(summary.totalCostEuro) }}</p>
              <p class="metric-label">Total cost</p>
            </article>
            <article class="glass-card metric">
              <p class="metric-value">{{ formatAverage(summary.averagePleasantness) }}</p>
              <p class="metric-label">Average pleasantness</p>
              <p v-if="averageWord" class="metric-hint">closest to {{ averageWord }}</p>
            </article>
          </div>
        </section>

        <!-- ── Tabella ──────────────────────────────────────────────── -->
        <section class="glass-card panel" aria-labelledby="table-heading">
          <div class="panel-head">
            <h2 id="table-heading" class="section-title">Activities</h2>
            <ion-button
                fill="outline"
                size="small"
                :disabled="exporting || loading || totalItems === 0"
                @click="exportCsv"
            >
              <ion-icon slot="start" :icon="downloadOutline" aria-hidden="true" />
              {{ exporting ? 'Preparing…' : 'Export CSV (current filters)' }}
            </ion-button>
          </div>

          <!-- Primo caricamento -->
          <div v-if="loading && !loaded" class="state-block" role="status" aria-live="polite">
            <ion-spinner name="crescent" aria-hidden="true" />
            <p>Loading activities…</p>
          </div>

          <!-- Errore -->
          <div v-else-if="error" class="state-block state-block--error" role="alert">
            <ion-icon :icon="alertCircleOutline" aria-hidden="true" />
            <p>{{ error }}</p>
            <ion-button fill="outline" size="small" @click="load">
              <ion-icon slot="start" :icon="refreshOutline" aria-hidden="true" />
              Retry
            </ion-button>
          </div>

          <!-- Vuoto -->
          <div v-else-if="items.length === 0 && !loading" class="state-block" role="status">
            <ion-icon :icon="hasActiveFilters ? searchOutline : fileTrayOutline" aria-hidden="true" />
            <p>
              {{ hasActiveFilters
                ? 'No activity matches the current filters.'
                : 'No activity has been logged yet.' }}
            </p>
            <ion-button v-if="hasActiveFilters" fill="outline" size="small" @click="resetFilters">
              Reset filters
            </ion-button>
          </div>

          <template v-else>
            <p class="result-count" aria-live="polite">
              <ion-spinner v-if="loading" name="dots" class="inline-spinner" aria-hidden="true" />
              {{ loading ? 'Updating…' : rangeLabel }}
            </p>

            <!-- Scorrimento orizzontale sugli schermi stretti. Il contenitore è
                 focusabile perché la tastiera possa scorrerlo. -->
            <div
                class="table-scroll"
                :class="{ 'is-stale': loading }"
                tabindex="0"
                role="region"
                aria-labelledby="table-heading"
            >
              <table class="data-table">
                <caption class="sr-only">
                  Activities, sorted by {{ sortLabel }} ({{ dir === 'asc' ? 'ascending' : 'descending' }}).
                  Column headers with a button can be sorted.
                </caption>
                <thead>
                  <tr>
                    <th
                        v-for="column in columns"
                        :key="column.label"
                        scope="col"
                        :class="column.className"
                        :aria-sort="column.sort ? ariaSort(column.sort) : undefined"
                    >
                      <button
                          v-if="column.sort"
                          type="button"
                          class="sort-btn"
                          :class="{ 'sort-btn--active': sort === column.sort }"
                          @click="toggleSort(column.sort)"
                      >
                        {{ column.label }}
                        <ion-icon :icon="sortIcon(column.sort)" aria-hidden="true" />
                      </button>
                      <template v-else>{{ column.label }}</template>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="item in items" :key="item.activityId">
                    <td class="nowrap">{{ formatDay(item.activityDate) }}</td>
                    <td class="nowrap">
                      <template v-if="item.startTime && item.endTime">
                        {{ formatTimeRange(item.startTime, item.endTime) }}
                        <span v-if="endsOnLaterDay(item.startTime, item.endTime)" class="next-day-tag">+1 day</span>
                      </template>
                      <span v-else class="muted">—</span>
                    </td>
                    <td class="nowrap num">{{ item.durationMins !== null ? formatDuration(item.durationMins) : '—' }}</td>
                    <td class="nowrap num">#{{ item.userId }}</td>
                    <td class="nowrap">{{ item.activityTypeName }}</td>
                    <td class="cell-name">{{ item.name || '—' }}</td>
                    <td class="cell-details">
                      <template v-if="item.details">
                        <span :class="{ 'details-clamped': !expanded.has(item.activityId) }">{{ item.details }}</span>
                        <button
                            v-if="item.details.length > DETAILS_PREVIEW"
                            type="button"
                            class="more-btn"
                            :aria-expanded="expanded.has(item.activityId)"
                            @click="toggleExpanded(item.activityId)"
                        >
                          {{ expanded.has(item.activityId) ? 'Less' : 'More' }}
                        </button>
                      </template>
                      <span v-else class="muted">—</span>
                    </td>
                    <td class="nowrap">{{ recurrenceLabel(item.recurrence) }}</td>
                    <td class="nowrap">
                      <span
                          v-if="item.pleasantness !== null"
                          :class="{ positive: item.pleasantness > 0, negative: item.pleasantness < 0 }"
                      >{{ formatPleasantness(item.pleasantness) }}</span>
                      <span v-else class="muted">—</span>
                    </td>
                    <td class="nowrap">{{ locationLabel(item.location) }}</td>
                    <td class="nowrap num">{{ formatCost(item.costEuro) }}</td>
                    <!-- Ora del partecipante quando il suo fuso è noto, altrimenti
                         ora del server: la seconda riga dice sempre quale delle
                         due si sta leggendo, perché a occhio sono indistinguibili. -->
                    <td class="nowrap muted" :title="loggedAtTitle(item)">
                      {{ formatDateTime(item.createdAtLocal ?? item.createdAt) }}
                      <span v-if="item.createdAt" class="zone-hint">{{ loggedAtZone(item) }}</span>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>

            <!-- ── Paginazione ────────────────────────────────────────── -->
            <nav class="pagination" aria-label="Pagination">
              <ion-item class="glass-input page-size" lines="none">
                <ion-select
                    :value="size"
                    label="Rows per page"
                    label-placement="start"
                    interface="popover"
                    :interface-options="selectOverlay"
                    @ionChange="onPageSizeChange"
                >
                  <ion-select-option v-for="option in PAGE_SIZE_OPTIONS" :key="option" :value="option">
                    {{ option }}
                  </ion-select-option>
                </ion-select>
              </ion-item>

              <div class="page-controls">
                <ion-button
                    fill="outline"
                    size="small"
                    :disabled="page === 0 || loading"
                    @click="previousPage"
                >
                  <ion-icon slot="start" :icon="chevronBackOutline" aria-hidden="true" />
                  Previous
                </ion-button>
                <span class="page-indicator" aria-live="polite">
                  Page {{ page + 1 }} of {{ Math.max(totalPages, 1) }}
                </span>
                <ion-button
                    fill="outline"
                    size="small"
                    :disabled="page >= totalPages - 1 || loading"
                    @click="nextPage"
                >
                  Next
                  <ion-icon slot="end" :icon="chevronForwardOutline" aria-hidden="true" />
                </ion-button>
              </div>
            </nav>
          </template>
        </section>
      </div>
    </ion-content>
  </ion-page>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import {
  IonPage, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonButton,
  IonIcon, IonSpinner, IonSearchbar, IonItem, IonInput, IonSelect, IonSelectOption
} from '@ionic/vue';
import {
  alertCircleOutline, arrowBackOutline, arrowDownOutline, arrowUpOutline,
  chevronBackOutline, chevronForwardOutline, downloadOutline, fileTrayOutline,
  filterOutline, refreshOutline, searchOutline, swapVerticalOutline
} from 'ionicons/icons';
import { useToast } from '@/composables/useToast';
import { downloadBlob } from '@/composables/downloadBlob';
import {
  PAGE_SIZE_OPTIONS,
  useAdminActivities,
  type AdminActivity,
  type FilterParticipant,
  type SortField
} from '@/composables/useAdminActivities';
import {
  endsOnLaterDay, formatDuration, formatTimeRange
} from '@/composables/useActivityTime';
import {
  PLEASANTNESS_LABELS, PLEASANTNESS_MAX, PLEASANTNESS_MIN, formatPleasantness
} from '@/constants/pleasantness';

/** Oltre questa lunghezza i dettagli si accorciano e compare "More". */
const DETAILS_PREVIEW = 60;

const router = useRouter();
const { showToast } = useToast();

const {
  filters, sort, dir, page, size, items, summary, totalItems, totalPages,
  loading, error, loaded, filterOptions, hasActiveFilters,
  load, loadFilterOptions, applyFiltersNow, resetFilters, toggleSort, setPageSize,
  nextPage, previousPage, ariaSort, fetchCsv
} = useAdminActivities();

const exporting = ref(false);
/** Righe con i dettagli espansi. */
const expanded = ref(new Set<number>());

const selectOverlay = { cssClass: 'ion-dark catppuccin-select-overlay' };

/** Scala dal più basso al più alto, come si legge un intervallo "da… a…". */
const pleasantnessScale = Array.from(
    { length: PLEASANTNESS_MAX - PLEASANTNESS_MIN + 1 },
    (_, index) => PLEASANTNESS_MIN + index
);

interface Column {
  label: string;
  sort?: SortField;
  className?: string;
}

/** Intestazioni; le colonne con `sort` sono ordinabili lato server. */
const columns: Column[] = [
  { label: 'Date', sort: 'activityDate' },
  { label: 'Time', sort: 'startTime' },
  { label: 'Duration', sort: 'durationMins' },
  { label: 'Participant', sort: 'userId' },
  { label: 'Category', sort: 'activityType' },
  { label: 'Name' },
  { label: 'Details', className: 'col-details' },
  { label: 'Recurrence' },
  { label: 'Pleasantness', sort: 'pleasantness' },
  { label: 'Location' },
  { label: 'Cost', sort: 'costEuro' },
  { label: 'Logged at', sort: 'createdAt' }
];

const sortLabel = computed(
    () => columns.find((column) => column.sort === sort.value)?.label.toLowerCase() ?? sort.value
);

const rangeLabel = computed(() => {
  if (totalItems.value === 0) return '';
  const first = page.value * size.value + 1;
  const last = Math.min(first + items.value.length - 1, totalItems.value);
  const noun = totalItems.value === 1 ? 'activity' : 'activities';
  return `Showing ${first}–${last} of ${totalItems.value} ${noun}`
      + (hasActiveFilters.value ? ' matching the filters' : '');
});

/* ---------- formattazione ---------- */

const participantLabel = (participant: FilterParticipant): string =>
    `Participant #${participant.userId} (${participant.activityCount} `
    + `${participant.activityCount === 1 ? 'activity' : 'activities'})`;

/** `YYYY-MM-DD` -> `DD/MM/YYYY` a mano: `new Date()` sposterebbe il giorno a ovest di UTC. */
function formatDay(value: string | null): string {
  if (!value) return '—';
  const [year, month, day] = value.slice(0, 10).split('-');
  return day && month && year ? `${day}/${month}/${year}` : value;
}

function formatDateTime(value: string | null): string {
  if (!value) return '—';
  const time = value.slice(11, 16);
  return time ? `${formatDay(value)}, ${time}` : formatDay(value);
}

/** Su quale orologio è espressa l'ora di registrazione mostrata in tabella. */
function loggedAtZone(item: AdminActivity): string {
  return item.createdAtLocal && item.timeZone ? item.timeZone : 'server time';
}

/** Dettaglio al passaggio del mouse: l'altra lettura della stessa ora. */
function loggedAtTitle(item: AdminActivity): string {
  if (!item.createdAt) return '';
  return item.createdAtLocal && item.timeZone
      ? `Participant's local time (${item.timeZone}). Server time: ${formatDateTime(item.createdAt)}.`
      : 'Server time: the participant\'s time zone was not recorded for this entry.';
}

/** I minuti totali diventano ore: "1234 h 5 min" si legge meglio di "74045 min". */
function formatTotalTime(minutes: number): string {
  return minutes > 0 ? formatDuration(minutes) : '0 h';
}

function formatCost(value: string | null): string {
  if (value === null || value === undefined || value === '') return '—';
  const parsed = Number(value);
  return Number.isFinite(parsed) ? `€${parsed.toFixed(2)}` : `€${value}`;
}

function formatAverage(value: number | null): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '—';
  const rounded = Math.round(value * 10) / 10;
  return rounded > 0 ? `+${rounded.toFixed(1)}` : rounded.toFixed(1);
}

/** Parola della scala più vicina alla media, per leggere il numero. */
const averageWord = computed(() => {
  const value = summary.value.averagePleasantness;
  if (value === null || value === undefined || !Number.isFinite(value)) return '';
  return PLEASANTNESS_LABELS[Math.round(value)] ?? '';
});

const recurrenceLabel = (value: 'R' | 'E' | null): string =>
    value === 'R' ? 'Routinary' : value === 'E' ? 'Exceptional' : '—';

const LOCATION_LABELS: Record<string, string> = {
  home: 'At home',
  work: 'At work',
  outside: 'Outside',
  other: 'Other'
};

const locationLabel = (value: string | null): string =>
    (value ? LOCATION_LABELS[value] ?? value : '—');

function sortIcon(field: SortField): string {
  if (sort.value !== field) return swapVerticalOutline;
  return dir.value === 'asc' ? arrowUpOutline : arrowDownOutline;
}

/* ---------- interazioni ---------- */

function toggleExpanded(activityId: number): void {
  const next = new Set(expanded.value);
  if (next.has(activityId)) next.delete(activityId);
  else next.add(activityId);
  expanded.value = next;
}

function onPageSizeChange(event: CustomEvent<{ value?: unknown }>): void {
  const value = Number(event.detail?.value);
  if (Number.isFinite(value)) void setPageSize(value);
}

async function exportCsv(): Promise<void> {
  exporting.value = true;
  try {
    const blob = await fetchCsv();
    const suffix = hasActiveFilters.value ? '-filtered' : '';
    downloadBlob(blob, `chronogram-activities${suffix}.csv`);
  } catch {
    await showToast('Export failed. Please try again.', 'danger');
  } finally {
    exporting.value = false;
  }
}

const goToDashboard = () => router.push({ name: 'AdminDashboard' });

onMounted(() => {
  void Promise.all([load(), loadFilterOptions()]);
});
</script>

<style scoped>
/* Pagina da desktop prima di tutto (la tabella), ma usabile nella WebView:
   la tabella scorre in orizzontale e i filtri si impilano. */
.admin-container {
  max-width: 1400px;
  margin-inline: auto;
  padding-bottom: var(--space-6);
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}

.back-icon {
  font-size: 1.4rem;
  color: var(--peach);
}

.panel {
  padding: var(--space-4);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  flex-wrap: wrap;
  margin-bottom: var(--space-3);
}

.section-title {
  font-size: var(--font-lg);
  font-weight: var(--font-weight-semibold);
  color: var(--text);
  margin: 0;
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  flex-wrap: wrap;
}

.section-title ion-icon {
  color: var(--peach);
  align-self: center;
}

.section-subtitle {
  font-size: var(--font-sm);
  font-weight: var(--font-weight-medium);
  color: var(--subtext0);
}

.reset-btn {
  --color: var(--peach);
  min-height: var(--touch-target);
}

/* ── Filtri ───────────────────────────────────────────────── */

.searchbar {
  --background: var(--surface1);
  --color: var(--text);
  --placeholder-color: var(--overlay1);
  --icon-color: var(--peach);
  --border-radius: var(--radius-md);
  padding: 0;
  margin-bottom: var(--space-3);
}

.filter-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 13rem), 1fr));
  gap: 0 var(--space-3);
}

/* `glass-input` porta un margine pensato per i form a colonna: qui lo
   spazio lo dà la griglia. */
.filter-field {
  margin-bottom: var(--space-3);
}

/* ── Riepilogo ────────────────────────────────────────────── */

.metric-grid {
  margin-top: var(--space-3);
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: var(--space-3);
  transition: opacity 120ms ease;
}

.metric {
  padding: var(--space-4);
}

.metric-value {
  font-size: var(--font-xl);
  font-weight: var(--font-weight-bold);
  color: var(--text);
  margin: 0;
  line-height: 1.15;
  font-variant-numeric: tabular-nums;
}

.metric-label {
  font-size: var(--font-base);
  color: var(--subtext1);
  margin: var(--space-2) 0 0;
}

.metric-hint {
  font-size: var(--font-xs);
  color: var(--subtext0);
  margin: var(--space-1) 0 0;
}

/* Dati in aggiornamento: restano leggibili ma dichiarano di essere vecchi. */
.is-stale {
  opacity: 0.55;
}

/* ── Tabella ──────────────────────────────────────────────── */

.result-count {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-sm);
  color: var(--subtext0);
  margin: 0 0 var(--space-2);
  min-height: 1.5em;
}

.inline-spinner {
  width: 1.2rem;
  height: 1.2rem;
  color: var(--peach);
}

.table-scroll {
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
  border: 1px solid var(--glass-border);
  border-radius: var(--radius-md);
  transition: opacity 120ms ease;
}

.table-scroll:focus-visible {
  outline: 2px solid var(--peach);
  outline-offset: 2px;
}

.data-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--font-sm);
  color: var(--text);
}

.data-table th,
.data-table td {
  text-align: left;
  vertical-align: top;
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--surface1);
}

.data-table thead th {
  position: sticky;
  top: 0;
  background: var(--surface0);
  color: var(--subtext1);
  font-weight: var(--font-weight-semibold);
  white-space: nowrap;
}

.data-table tbody tr:hover {
  background: color-mix(in srgb, var(--mauve) 8%, transparent);
}

.sort-btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  min-height: 36px;
  padding: 0;
  font: inherit;
  color: inherit;
  background: transparent;
  border: 0;
  cursor: pointer;
}

.sort-btn ion-icon {
  font-size: 0.95rem;
  color: var(--overlay1);
}

.sort-btn--active,
.sort-btn--active ion-icon {
  color: var(--peach);
}

.sort-btn:focus-visible {
  outline: 2px solid var(--peach);
  outline-offset: 2px;
  border-radius: var(--radius-sm);
}

.nowrap {
  white-space: nowrap;
}

.num {
  font-variant-numeric: tabular-nums;
}

.muted {
  color: var(--subtext0);
}

/* Seconda riga della cella "Logged at": su quale orologio è l'ora mostrata. */
.zone-hint {
  display: block;
  font-size: var(--font-xs, 0.75rem);
  color: var(--overlay1);
}

.cell-name {
  min-width: 9rem;
  overflow-wrap: anywhere;
}

.col-details,
.cell-details {
  min-width: 14rem;
  max-width: 22rem;
}

.cell-details {
  overflow-wrap: anywhere;
  white-space: pre-line;
}

/* Due righe di anteprima; il testo intero resta nel DOM (screen reader). */
.details-clamped {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.more-btn {
  margin-top: var(--space-1);
  padding: 0;
  min-height: 28px;
  font: inherit;
  font-size: var(--font-xs);
  color: var(--peach);
  background: transparent;
  border: 0;
  text-decoration: underline;
  cursor: pointer;
}

.more-btn:focus-visible {
  outline: 2px solid var(--peach);
  outline-offset: 2px;
}

.next-day-tag {
  display: inline-block;
  margin-inline-start: var(--space-1);
  padding: 0 var(--space-2);
  font-size: var(--font-xs);
  color: var(--lavender);
  border: 1px solid color-mix(in srgb, var(--lavender) 55%, transparent);
  border-radius: var(--radius-pill);
}

.positive {
  color: var(--ion-color-success);
}

.negative {
  color: var(--ion-color-danger);
}

.state-block--error ion-icon {
  color: var(--red);
}

/* ── Paginazione ──────────────────────────────────────────── */

.pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--space-3);
  margin-top: var(--space-4);
}

.page-size {
  margin-bottom: 0;
  min-width: 13rem;
}

.page-controls {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.page-controls ion-button {
  min-height: var(--touch-target);
}

.page-indicator {
  font-size: var(--font-sm);
  color: var(--subtext0);
}
</style>
