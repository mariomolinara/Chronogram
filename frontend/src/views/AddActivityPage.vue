<!-- File: src/views/AddActivityPage.vue -->
<template>
  <ion-page>
    <!-- HEADER -->
    <ion-header>
      <ion-toolbar>
        <ion-title class="title-centered">
          <ion-icon :icon="clipboardOutline" class="title-icon" aria-hidden="true" />
          {{ isEdit ? 'Edit Activity' : 'New Activity' }}
        </ion-title>
        <ion-note slot="end" class="date-note">{{ headerDate }}</ion-note>
      </ion-toolbar>
    </ion-header>

    <!-- CONTENT -->
    <ion-content :fullscreen="true" class="ion-padding content-safe">
      <div class="activity-container">

        <div class="form-wrapper">

          <!-- ── AI ENTRY POINT ─────────────────────────────────────────
               Sostituisce il FAB anonimo: l'affordance dichiara cosa fa,
               sta nel punto della pagina in cui l'utente decide "compilo a
               mano o mi faccio aiutare?" e non copre più i pulsanti in
               fondo alla form. -->
          <section class="ai-assist">
            <button
                ref="aiEntryButton"
                type="button"
                class="ai-assist-card"
                aria-haspopup="dialog"
                aria-label="Fill with AI: describe your activity and we fill the form fields for you"
                @click="openAIModal"
            >
              <span class="ai-assist-icon" aria-hidden="true">
                <ion-icon :icon="sparkles" />
              </span>
              <span class="ai-assist-copy">
                <span class="ai-assist-title">Fill with AI</span>
                <span class="ai-assist-sub">
                  Describe your activity in plain words — we fill the fields, you review and save.
                </span>
              </span>
              <ion-icon :icon="chevronForwardOutline" class="ai-assist-chevron" aria-hidden="true" />
            </button>

            <!-- Promemoria persistente: il toast è effimero, questo resta
                 finché l'utente non salva o lo chiude. Riporta anche la frase
                 inviata all'AI: senza di essa l'utente non ha modo di
                 confrontare quello che ha chiesto con i campi compilati. -->
            <div v-if="showAiReview" class="ai-review">
              <ion-icon :icon="sparkles" class="ai-review-icon" aria-hidden="true" />
              <div class="ai-review-body">
                <!-- Prima l'azione da compiere, poi la citazione che la
                     motiva: invertendo l'ordine il riquadro della frase, più
                     pesante, si prende l'attenzione e l'istruzione scade a
                     didascalia. -->
                <span class="ai-review-text">
                  Filled by AI. Check the highlighted fields before saving.
                </span>
                <!-- `tabindex="0"`: il blocco può scorrere e senza focus da
                     tastiera il testo eccedente sarebbe irraggiungibile. -->
                <div
                    v-if="lastAiPrompt"
                    class="ai-review-prompt"
                    tabindex="0"
                    role="group"
                    aria-label="The request you sent to the AI"
                >
                  <span class="ai-review-prompt-label">Your request</span>
                  <q class="ai-review-prompt-text">{{ lastAiPrompt }}</q>
                </div>
              </div>
              <button
                  type="button"
                  class="ai-review-close tap-target"
                  aria-label="Dismiss the AI notice"
                  @click="dismissAiReview"
              >
                <ion-icon :icon="closeOutline" aria-hidden="true" />
              </button>
            </div>
          </section>

          <!-- ── LOG AGAIN ──────────────────────────────────────────────
               Scorciatoia per le attività ricorrenti: solo in creazione, e
               solo se il backend ne restituisce qualcuna. Un fallimento non
               mostra nulla: è una comodità, non un dato della pagina. -->
          <section
              v-if="!isEdit && recentActivities.length > 0"
              class="recent"
              aria-labelledby="recent-label"
          >
            <span id="recent-label" class="recent-label">Log again</span>
            <div class="recent-list" role="group" aria-labelledby="recent-label">
              <button
                  v-for="(recent, index) in recentActivities"
                  :key="`${recent.activityTypeId}-${recent.name ?? ''}-${index}`"
                  type="button"
                  class="recent-chip"
                  :aria-label="recentAriaLabel(recent)"
                  @click="applyRecent(recent)"
              >
                <ion-icon :icon="repeatOutline" aria-hidden="true" />
                <span class="recent-name">{{ recent.name || recent.activityTypeName }}</span>
                <span v-if="recent.durationMins" class="recent-duration" aria-hidden="true">
                  {{ formatDuration(recent.durationMins) }}
                </span>
              </button>
            </div>
            <p class="sr-only" role="status" aria-live="polite">{{ recentNotice }}</p>
          </section>

          <FormLegend />

          <ion-list lines="none">
            <!-- Name -->
            <ion-item
                :class="[fieldClass('name'), aiClass('name')]"
                class="glass-input"
                data-field="name"
            >
              <ion-icon slot="start" :icon="clipboardOutline" class="input-icon" aria-hidden="true" />
              <ion-input
                  v-model="activity.name"
                  :maxlength="150"
                  label-placement="floating"
                  :aria-invalid="!!errorFor('name')"
              >
                <div slot="label">Name of Activity <RequiredMark /></div>
              </ion-input>
            </ion-item>
            <FieldError :message="errorFor('name')" />

            <!-- Date -->
            <!-- Etichette "stacked": i controlli nativi data/ora mostrano già
                 il proprio segnaposto (gg/mm/aaaa, --:--) e un'etichetta
                 flottante ci finirebbe sopra. -->
            <ion-item
                :class="fieldClass('activityDate')"
                class="glass-input"
                data-field="activityDate"
            >
              <ion-icon slot="start" :icon="calendarOutline" class="input-icon" aria-hidden="true" />
              <ion-input
                  v-model="activity.activityDate"
                  type="date"
                  :max="today"
                  label-placement="stacked"
                  :aria-invalid="!!errorFor('activityDate')"
              >
                <div slot="label">Date <RequiredMark /></div>
              </ion-input>
            </ion-item>
            <FieldError :message="errorFor('activityDate')" />

            <!-- Start / End -->
            <div class="time-grid">
              <div class="time-cell">
                <ion-item
                    :class="[fieldClass('startTime'), aiClass('startTime')]"
                    class="glass-input"
                    data-field="startTime"
                >
                  <ion-icon slot="start" :icon="timeOutline" class="input-icon" aria-hidden="true" />
                  <ion-input
                      v-model="activity.startTime"
                      type="time"
                      label-placement="stacked"
                      :aria-invalid="!!errorFor('startTime')"
                      :aria-describedby="startSuggested ? 'start-suggested' : undefined"
                  >
                    <div slot="label">Start time <RequiredMark v-if="timesRequired" /></div>
                  </ion-input>
                </ion-item>
                <FieldError :message="errorFor('startTime')" />
              </div>
              <div class="time-cell">
                <ion-item
                    :class="[fieldClass('endTime'), aiClass('endTime')]"
                    class="glass-input"
                    data-field="endTime"
                >
                  <ion-icon slot="start" :icon="flagOutline" class="input-icon" aria-hidden="true" />
                  <ion-input
                      v-model="activity.endTime"
                      type="time"
                      label-placement="stacked"
                      :aria-invalid="!!errorFor('endTime')"
                  >
                    <div slot="label">End time <RequiredMark v-if="timesRequired" /></div>
                  </ion-input>
                </ion-item>
                <FieldError :message="errorFor('endTime')" />
              </div>
            </div>

            <!-- Durata calcolata: sola lettura, annunciata quando cambia. -->
            <p class="duration-readout" role="status" aria-live="polite">
              <template v-if="span.ok">
                <ion-icon :icon="hourglassOutline" aria-hidden="true" />
                <span>Duration: <strong>{{ formatDuration(span.durationMins) }}</strong></span>
                <span v-if="span.endsNextDay" class="next-day-note">
                  · ends the next day ({{ formatDisplayDate(nextDay) }})
                </span>
              </template>
              <template v-else-if="!showMinutesInput">
                <span class="duration-placeholder">
                  Enter the start and end time: the duration is calculated for you.
                </span>
              </template>
            </p>
            <p v-if="startSuggested" id="start-suggested" class="field-hint">
              Start time suggested from the end of your previous activity.
            </p>
            <p v-if="isLegacyEdit && !span.ok" class="field-hint">
              This activity was logged before start and end times existed. You can add them now,
              or leave both empty and keep the duration in minutes.
            </p>

            <!-- Duration (solo attività legacy senza orari) -->
            <template v-if="showMinutesInput">
              <ion-item
                  :class="[fieldClass('durationMins'), aiClass('durationMins')]"
                  class="glass-input"
                  data-field="durationMins"
              >
                <ion-icon slot="start" :icon="hourglassOutline" class="input-icon" aria-hidden="true" />
                <ion-input
                    v-model.number="activity.durationMins"
                    type="number"
                    label-placement="floating"
                    min="1"
                    max="1440"
                    :aria-invalid="!!errorFor('durationMins')"
                >
                  <div slot="label">Duration (minutes) <RequiredMark /></div>
                </ion-input>
              </ion-item>
              <FieldError :message="errorFor('durationMins')" />
            </template>

            <!-- Details -->
            <ion-item :class="aiClass('details')" class="glass-input">
              <ion-icon slot="start" :icon="documentTextOutline" class="input-icon" aria-hidden="true" />
              <ion-textarea
                  v-model="activity.details"
                  :auto-grow="true"
                  :maxlength="400"
                  counter
                  label="Details"
                  label-placement="floating"
                  placeholder="Add extra notes..."
              />
            </ion-item>

            <!-- Type -->
            <ion-item
                :class="[fieldClass('activityTypeId'), aiClass('activityTypeId')]"
                class="glass-input"
                data-field="activityTypeId"
            >
              <ion-icon slot="start" :icon="pricetagsOutline" class="input-icon" aria-hidden="true" />
              <ion-select
                  v-model="activity.activityTypeId"
                  label-placement="floating"
                  interface="popover"
                  :interface-options="{ cssClass: 'ion-dark catppuccin-select-overlay' }"
                  :aria-invalid="!!errorFor('activityTypeId')"
              >
                <div slot="label">Type of activity <RequiredMark /></div>
                <ion-select-option
                    v-for="type in activityTypes"
                    :key="type.activityTypeId"
                    :value="type.activityTypeId"
                >
                  {{ type.name }}
                </ion-select-option>
              </ion-select>
            </ion-item>
            <FieldError :message="errorFor('activityTypeId')" />

            <!-- Pleasantness -->
            <ion-item :class="aiClass('pleasantness')" class="glass-input">
              <ion-icon slot="start" :icon="happyOutline" class="input-icon" aria-hidden="true" />
              <div class="pleasantness-container">
                <ion-label id="pleasantness-label">Pleasantness</ion-label>
                <div class="stepper-wrapper">
                  <ion-button
                      fill="clear"
                      size="small"
                      aria-label="Decrease pleasantness"
                      @click="adjustPleasantness(-1)"
                  >
                    −
                  </ion-button>
                  <span
                      class="stepper-value"
                      role="status"
                      aria-labelledby="pleasantness-label"
                      :class="{
                        'positive': activity.pleasantness > 0,
                        'negative': activity.pleasantness < 0
                      }"
                  >
                    {{ formatPleasantness(activity.pleasantness) }}
                  </span>
                  <ion-button
                      fill="clear"
                      size="small"
                      aria-label="Increase pleasantness"
                      @click="adjustPleasantness(1)"
                  >
                    +
                  </ion-button>
                </div>
              </div>
            </ion-item>

            <!-- Recurrence -->
            <ion-item
                :class="[fieldClass('recurrence'), aiClass('recurrence')]"
                class="glass-input"
                data-field="recurrence"
            >
              <ion-icon slot="start" :icon="repeatOutline" class="input-icon" aria-hidden="true" />
              <ion-select
                  v-model="activity.recurrence"
                  label-placement="floating"
                  interface="popover"
                  :interface-options="{ cssClass: 'ion-dark catppuccin-select-overlay' }"
                  :aria-invalid="!!errorFor('recurrence')"
              >
                <div slot="label">Recurrence <RequiredMark /></div>
                <ion-select-option value="R">Routinary (R)</ion-select-option>
                <ion-select-option value="E">Exceptional (E)</ion-select-option>
              </ion-select>
            </ion-item>
            <FieldError :message="errorFor('recurrence')" />

            <!-- Cost -->
            <ion-item :class="aiClass('costEuro')" class="glass-input">
              <ion-icon slot="start" :icon="cashOutline" class="input-icon" aria-hidden="true" />
              <ion-input
                  v-model="activity.costEuro"
                  type="text"
                  inputmode="decimal"
                  label="Cost (€)"
                  label-placement="floating"
                  :aria-label="'Cost'"
              />
            </ion-item>

            <!-- Location -->
            <ion-item :class="aiClass('location')" class="glass-input">
              <ion-icon slot="start" :icon="locationOutline" class="input-icon" aria-hidden="true" />
              <ion-select
                  v-model="activity.location"
                  label="Location"
                  label-placement="floating"
                  interface="popover"
                  :interface-options="{ cssClass: 'ion-dark catppuccin-select-overlay' }"
              >
                <ion-select-option value="home">At home</ion-select-option>
                <ion-select-option value="work">At work</ion-select-option>
                <ion-select-option value="outside">Outside</ion-select-option>
                <ion-select-option value="other">Other</ion-select-option>
              </ion-select>
            </ion-item>
          </ion-list>

          <ion-grid class="ion-margin-top">
            <ion-row class="ion-justify-content-around">
              <ion-col size="5">
                <ion-button expand="block" class="pill-button gradient-outline" @click="router.back()">Cancel</ion-button>
              </ion-col>
              <ion-col size="5">
                <!-- Il pulsante resta premibile: è la pressione a spiegare
                     cosa manca. Disabilitato solo durante il salvataggio. -->
                <ion-button
                    expand="block"
                    :disabled="isLoading"
                    class="pill-button gradient-outline"
                    @click="saveActivity"
                >
                  Save Activity
                </ion-button>
              </ion-col>
            </ion-row>
          </ion-grid>
        </div>
      </div>

      <!-- ── AI MODAL ────────────────────────────────────────────────
           Pattern dichiarativo (:is-open + @didDismiss), come nel resto
           dell'app. -->
      <ion-modal
          class="ai-modal"
          :is-open="isModalOpen"
          @did-present="focusPrompt"
          @did-dismiss="closeAIModal"
      >
        <ion-header>
          <ion-toolbar>
            <ion-title>Fill with AI</ion-title>
            <ion-buttons slot="end">
              <ion-button aria-label="Close the AI assistant" @click="isModalOpen = false">Close</ion-button>
            </ion-buttons>
          </ion-toolbar>
        </ion-header>

        <ion-content class="ion-padding">
          <p class="ai-intro">
            Describe your activity in your own words: we fill in the form for you, then
            you review the fields and save.
          </p>

          <ion-item class="glass-input">
            <ion-icon slot="start" :icon="chatbubbleEllipsesOutline" class="input-icon" aria-hidden="true" />
            <ion-textarea
                ref="promptField"
                v-model="naturalInput"
                :auto-grow="true"
                :rows="4"
                :maxlength="400"
                counter
                label="Your description"
                label-placement="floating"
                placeholder="e.g. Gym session this morning from 7:30 to 9:00, €12 for the day pass, felt great afterwards — at the sports centre."
            />
          </ion-item>

          <div class="ai-examples">
            <span id="ai-examples-label" class="ai-examples-label">Or start from an example</span>
            <div class="ai-examples-list" role="group" aria-labelledby="ai-examples-label">
              <button
                  v-for="example in aiExamples"
                  :key="example.label"
                  type="button"
                  class="ai-example"
                  @click="useExample(example.text)"
              >
                <ion-icon :icon="example.icon" aria-hidden="true" />
                <span>{{ example.label }}</span>
              </button>
            </div>
          </div>

          <p class="ai-hint">
            The more you mention — when you started and finished, what it cost, how you felt,
            where you were — the more fields we can fill.
          </p>

          <div
              v-if="aiNotice"
              class="ai-alert"
              :class="`ai-alert--${aiNotice.tone}`"
              role="alert"
          >
            <ion-icon
                :icon="aiNotice.tone === 'error' ? alertCircleOutline : informationCircleOutline"
                aria-hidden="true"
            />
            <span>{{ aiNotice.text }}</span>
          </div>
        </ion-content>

        <ion-footer class="ai-footer">
          <ion-toolbar>
            <div class="ai-actions">
              <ion-button fill="clear" @click="isModalOpen = false">Cancel</ion-button>
              <ion-button
                  class="pill-button peach-gradient"
                  :disabled="isExtracting || !naturalInput.trim()"
                  @click="handleMagicInput"
              >
                <ion-spinner v-if="isExtracting" slot="start" name="crescent" />
                <ion-icon v-else slot="start" :icon="sparkles" aria-hidden="true" />
                {{ isExtracting ? 'Reading your text…' : 'Fill the form' }}
              </ion-button>
            </div>
          </ion-toolbar>
        </ion-footer>
      </ion-modal>

      <ion-loading :is-open="isLoading" message="Saving activity..." />
    </ion-content>
  </ion-page>
</template>

<script setup lang="ts">
import { reactive, ref, computed, onMounted, onUnmounted, nextTick, watch } from 'vue';
import { useRouter, useRoute } from 'vue-router';
import {
  IonPage, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons,
  IonButton, IonIcon, IonItem, IonLabel, IonInput, IonTextarea, IonSelect,
  IonSelectOption, IonNote, IonModal, IonSpinner, IonFooter,
  IonLoading, IonGrid, IonRow, IonCol, IonList
} from '@ionic/vue';

import {
  sparkles, clipboardOutline, timeOutline, documentTextOutline,
  pricetagsOutline, happyOutline, repeatOutline, cashOutline, locationOutline,
  chevronForwardOutline, closeOutline, alertCircleOutline, informationCircleOutline,
  chatbubbleEllipsesOutline, barbellOutline, peopleOutline, cartOutline,
  calendarOutline, flagOutline, hourglassOutline
} from 'ionicons/icons';

import { api, apiErrorMessage } from '@/composables/useApi';
import { useToast } from '@/composables/useToast';
import {
  collectErrors, errorSummary, isBlank, requiredMessage, useFormValidation
} from '@/composables/useValidation';
import RequiredMark from '@/components/RequiredMark.vue';
import FieldError from '@/components/FieldError.vue';
import FormLegend from '@/components/FormLegend.vue';
import { useActivityStore } from '@/store/activityStore';
import { PLEASANTNESS_MIN, PLEASANTNESS_MAX, formatPleasantness } from '@/constants/pleasantness';
import {
  addDays, addMinutesToTime, computeSpan, dateOf, deviceTimeZone, formatDuration, isFutureDate,
  isValidDate, isValidTime, suggestedStartTime, timeOf, todayIso
} from '@/composables/useActivityTime';
import { syncLocalRemindersFromBackend } from '@/composables/usePushNotifications';

type Location = 'home' | 'work' | 'outside' | 'other';

interface ActivityType {
  activityTypeId: number;
  name: string;
}

/** Riga di `GET /api/activities/recent`: niente piacevolezza, niente orari. */
interface RecentActivity {
  name: string | null;
  details: string | null;
  activityTypeId: number;
  activityTypeName: string;
  recurrence: 'R' | 'E' | null;
  location: string | null;
  durationMins: number | null;
  costEuro: string | null;
}

/** Corpo di `/api/activities/create` e `/update`. */
interface ActivityPayload {
  activityId?: number;
  name: string;
  details: string;
  pleasantness: number;
  activityTypeId: number | null;
  recurrence: 'R' | 'E' | '';
  costEuro: string;
  location: Location | '';
  durationMins: number | null;
  startTime?: string;
  endTime?: string;
  /** Zona IANA del dispositivo; solo in creazione (vedi `buildPayload`). */
  timeZone?: string;
  formVersion: number;
}

const router = useRouter();
const route = useRoute();
const { showToast } = useToast();

/* ---------- State ---------- */
const isLoading = ref(false);          // salvataggio (full-screen loader)
const isExtracting = ref(false);       // chiamata all'LLM (stato locale alla modale)
const isModalOpen = ref(false);
const naturalInput = ref('');
const activityTypes = ref<ActivityType[]>([]);
/** Limite superiore del selettore di data: nessuna attività nel futuro. */
const today = todayIso();
const isEdit = computed(() => !!route.query.id);
/**
 * Modifica di un'attività registrata prima che esistessero gli orari. Non si
 * costringe il partecipante a inventarli: lì gli orari sono facoltativi e resta
 * disponibile il vecchio campo in minuti finché sono vuoti.
 */
const isLegacyEdit = ref(false);

/** Attività recenti per "Log again" (solo in creazione). */
const recentActivities = ref<RecentActivity[]>([]);
/** Annuncio per screen reader dopo il tap su una scorciatoia. */
const recentNotice = ref('');
/**
 * Inizio proposto automaticamente (fine dell'attività precedente). Serve a
 * distinguerlo da un valore scritto dall'utente: solo il primo può essere
 * sostituito quando cambia la data.
 */
const autoStart = ref<string | null>(null);

/** Messaggio inline nella modale: errore di rete oppure estrazione vuota. */
const aiNotice = ref<{ tone: 'error' | 'warning'; text: string } | null>(null);
/** Campi appena compilati dall'AI: guidano l'evidenziazione temporanea. */
const aiFilledFields = ref<string[]>([]);
/** Banner persistente "rivedi prima di salvare". */
const showAiReview = ref(false);
/**
 * Frase realmente usata per l'ultima estrazione riuscita. La textarea viene
 * svuotata alla chiusura della modale: senza questa copia l'utente si ritrova i
 * campi compilati e nessun modo di ricordare cosa aveva chiesto.
 */
const lastAiPrompt = ref('');

const promptField = ref<any>(null);
const aiEntryButton = ref<HTMLButtonElement | null>(null);
let highlightTimer: ReturnType<typeof setTimeout> | null = null;

/**
 * Data di partenza: in creazione quella passata dalla Home (`?date=`), se
 * valida e non futura; altrimenti oggi. In modifica la sovrascrive
 * `initFromQuery` con quella dell'attività.
 */
function initialDate(): string {
  const requested = route.query.date;
  return typeof requested === 'string' && isValidDate(requested) && !isFutureDate(requested, today)
      ? requested
      : today;
}

const activity = reactive({
  name: '',
  /** Usato solo dalle attività legacy senza orari: altrimenti è calcolato. */
  durationMins: null as number | null,
  details: '',
  pleasantness: 0,
  activityTypeId: null as number | null,
  recurrence: '' as 'R' | 'E' | '',
  costEuro: '',
  location: '' as Location | '',
  /** `YYYY-MM-DD` */
  activityDate: initialDate(),
  /** `HH:mm` (ora locale del partecipante, mai convertita) */
  startTime: '',
  endTime: '',
});

/** Esempi pronti: mostrano il "livello di dettaglio" che l'AI sa sfruttare. */
const aiExamples = [
  {
    label: 'Gym',
    icon: barbellOutline,
    text: 'Gym session this morning from 7:30 to 9:00, €12 for the day pass, felt great afterwards — at the sports centre.'
  },
  {
    label: 'Team meeting',
    icon: peopleOutline,
    text: 'Weekly team meeting at the office from 10:00 to 10:45, no cost, a bit tiring but useful.'
  },
  {
    label: 'Groceries',
    icon: cartOutline,
    text: 'Grocery shopping outside after work, from 18:15 to 18:50, spent €48, nothing special.'
  }
];

/* ---------- Orari e durata ---------- */

/**
 * Il controllo nativo `type="time"` può restituire anche i secondi
 * (`HH:mm:ss`) a seconda della piattaforma: si tiene solo `HH:mm`.
 */
const normalizedTime = (value: string | null | undefined): string => (value ?? '').slice(0, 5);

const span = computed(() =>
    computeSpan(activity.activityDate, normalizedTime(activity.startTime), normalizedTime(activity.endTime))
);

/** Orari obbligatori ovunque tranne che sulle attività legacy. */
const timesRequired = computed(() => !isLegacyEdit.value);

/** Il campo minuti resta solo per le attività legacy finché gli orari sono vuoti. */
const showMinutesInput = computed(
    () => isLegacyEdit.value && !activity.startTime && !activity.endTime
);

const nextDay = computed(() =>
    isValidDate(activity.activityDate) ? addDays(activity.activityDate, 1) : ''
);

const startSuggested = computed(
    () => !isEdit.value && !!autoStart.value && activity.startTime === autoStart.value
);

/** `YYYY-MM-DD` -> `DD/MM/YYYY`, ricomposta a mano (niente `Date`, niente fusi). */
function formatDisplayDate(value: string): string {
  if (!isValidDate(value)) return '';
  const [year, month, day] = value.split('-');
  return `${day}/${month}/${year}`;
}

const headerDate = computed(() => formatDisplayDate(activity.activityDate));

/* ---------- Validation ----------
   I messaggi dicono COME compilare il campo (intervallo ammesso, valori
   possibili): "invalid" da solo lascia l'utente a indovinare. */

/** Campi obbligatori, nell'ordine in cui compaiono nella form. */
const REQUIRED_ORDER = [
  'name', 'activityDate', 'startTime', 'endTime', 'durationMins', 'activityTypeId', 'recurrence'
] as const;
type RequiredField = (typeof REQUIRED_ORDER)[number];

const MIN_DURATION = 1;
const MAX_DURATION = 1440;

const { errors, isValid, errorFor, fieldClass, validateOnSubmit, reset: resetValidation } =
    useFormValidation<RequiredField>(() => {
      // Con `v-model.number` un campo svuotato torna stringa vuota: va trattato
      // come "mancante", non come "fuori intervallo".
      const raw = activity.durationMins;
      const duration = Number(raw);
      const durationMissing =
          raw === null || raw === undefined || String(raw).trim() === '' || Number.isNaN(duration);

      const date = activity.activityDate;
      const start = normalizedTime(activity.startTime);
      const end = normalizedTime(activity.endTime);
      // Sulle attività legacy gli orari sono facoltativi, ma a coppie: uno solo
      // non basta a calcolare la durata.
      const startMissing = timesRequired.value ? !start : (!start && !!end);
      const endMissing = timesRequired.value ? !end : (!end && !!start);

      return collectErrors<RequiredField>([
        {
          field: 'name',
          invalid: isBlank(activity.name),
          message: requiredMessage('Name')
        },
        {
          field: 'activityDate',
          invalid: !date,
          message: requiredMessage('Date')
        },
        {
          field: 'activityDate',
          invalid: !!date && !isValidDate(date),
          message: 'Enter a valid date'
        },
        {
          field: 'activityDate',
          invalid: isValidDate(date) && isFutureDate(date, today),
          message: 'The date cannot be in the future'
        },
        {
          field: 'startTime',
          invalid: startMissing,
          message: timesRequired.value
              ? requiredMessage('Start time')
              : 'Enter the start time too, or clear the end time'
        },
        {
          field: 'startTime',
          invalid: !!start && !isValidTime(start),
          message: 'Enter a valid start time (hh:mm)'
        },
        {
          field: 'endTime',
          invalid: endMissing,
          message: timesRequired.value
              ? requiredMessage('End time')
              : 'Enter the end time too, or clear the start time'
        },
        {
          field: 'endTime',
          invalid: !!end && !isValidTime(end),
          message: 'Enter a valid end time (hh:mm)'
        },
        {
          field: 'endTime',
          invalid: !span.value.ok && span.value.reason === 'zeroLength',
          message: 'End time must be different from start time'
        },
        {
          field: 'endTime',
          invalid: !span.value.ok && span.value.reason === 'tooLong',
          message: 'An activity can last at most 24 hours'
        },
        {
          field: 'durationMins',
          invalid: showMinutesInput.value && durationMissing,
          message: `Duration is required (${MIN_DURATION}-${MAX_DURATION} minutes)`
        },
        {
          field: 'durationMins',
          invalid: showMinutesInput.value && !durationMissing
              && (duration < MIN_DURATION || duration > MAX_DURATION),
          message: `Duration must be between ${MIN_DURATION} and ${MAX_DURATION} minutes`
        },
        {
          field: 'activityTypeId',
          invalid: !activity.activityTypeId,
          message: 'Select an activity type'
        },
        {
          field: 'recurrence',
          invalid: !activity.recurrence,
          message: 'Select a recurrence: Routinary or Exceptional'
        }
      ]);
    }, REQUIRED_ORDER);

/** Evidenziazione temporanea dei campi toccati dall'AI. */
const aiClass = (field: keyof typeof activity) => ({
  'ai-filled': aiFilledFields.value.includes(field)
});

const adjustPleasantness = (d: number) => {
  const v = activity.pleasantness + d;
  if (v >= PLEASANTNESS_MIN && v <= PLEASANTNESS_MAX) activity.pleasantness = v;
};

/* ---------- AI modal ---------- */
const openAIModal = () => {
  aiNotice.value = null;
  isModalOpen.value = true;
};

const closeAIModal = () => {
  isModalOpen.value = false;
  // Il focus torna al punto d'ingresso: nessuna trappola di focus per chi
  // naviga da tastiera o con screen reader.
  nextTick(() => aiEntryButton.value?.focus());
};

/** Focus sulla textarea appena la modale è presentata. */
async function focusPrompt() {
  await nextTick();
  try {
    await promptField.value?.$el?.setFocus?.();
  } catch {
    /* setFocus non disponibile (test/jsdom): ininfluente */
  }
}

function useExample(text: string) {
  naturalInput.value = text;
  aiNotice.value = null;
  focusPrompt();
}

function dismissAiReview() {
  showAiReview.value = false;
  aiFilledFields.value = [];
  lastAiPrompt.value = '';
}

/* ---------- Normalizzazione della risposta LLM ----------
   Il backend risponde SEMPRE 200: in caso di errore o di prompt non
   interpretabile ritorna un oggetto con tutti i campi null. Va quindi
   riconosciuta l'estrazione vuota, e i valori vanno riportati nel dominio
   ammesso dai controlli della form, altrimenti l'utente vedrebbe campi
   "non compilati" senza capirne il motivo. */

const LOCATION_SYNONYMS: Record<string, 'home' | 'work' | 'outside' | 'other'> = {
  home: 'home', house: 'home', 'at home': 'home',
  work: 'work', office: 'work', 'at work': 'work',
  outside: 'outside', outdoor: 'outside', outdoors: 'outside', out: 'outside',
  other: 'other'
};

function normalizeLocation(raw: unknown): 'home' | 'work' | 'outside' | 'other' | null {
  if (typeof raw !== 'string' || !raw.trim()) return null;
  return LOCATION_SYNONYMS[raw.trim().toLowerCase()] ?? 'other';
}

/** "7:30", "07:30", "07:30:00" -> "07:30"; qualsiasi altra cosa -> null. */
function normalizeAiTime(raw: unknown): string | null {
  if (typeof raw !== 'string') return null;
  const match = /^(\d{1,2}):(\d{2})(?::\d{2})?$/.exec(raw.trim());
  if (!match) return null;
  const candidate = `${match[1].padStart(2, '0')}:${match[2]}`;
  return isValidTime(candidate) ? candidate : null;
}

function normalizeCost(raw: unknown): string | null {
  if (raw === null || raw === undefined) return null;
  const cleaned = String(raw).replace(',', '.').replace(/[^0-9.]/g, '');
  return cleaned ? cleaned : null;
}

/**
 * Applica alla form solo i valori effettivamente estratti: un campo assente
 * nella risposta NON azzera quello che l'utente ha già scritto.
 * Ritorna l'elenco dei campi toccati.
 */
function applyExtraction(data: any): string[] {
  if (!data || typeof data !== 'object') return [];
  const filled: string[] = [];

  const name = typeof data.name === 'string' ? data.name.trim() : '';
  if (name) { activity.name = name; filled.push('name'); }

  // Orari prima della durata: la durata serve solo a ricavare la fine quando
  // l'AI ha capito l'inizio (o c'era già) ma non la fine.
  const start = normalizeAiTime(data.startTime);
  if (start) { activity.startTime = start; filled.push('startTime'); }

  const end = normalizeAiTime(data.endTime);
  if (end) { activity.endTime = end; filled.push('endTime'); }

  const duration = Number(data.durationMins ?? data.duration);
  if (Number.isFinite(duration) && duration > 0 && duration <= MAX_DURATION) {
    if (showMinutesInput.value) {
      // Attività legacy ancora senza orari: vale il vecchio campo in minuti.
      activity.durationMins = Math.round(duration);
      filled.push('durationMins');
    } else if (!end && activity.startTime && !activity.endTime) {
      const derivedEnd = addMinutesToTime(normalizedTime(activity.startTime), Math.round(duration));
      if (derivedEnd) { activity.endTime = derivedEnd; filled.push('endTime'); }
    }
  }

  const details = typeof data.details === 'string' ? data.details.trim() : '';
  if (details) { activity.details = details; filled.push('details'); }

  const pleasantness = Number(data.pleasantness);
  if (data.pleasantness !== null && data.pleasantness !== undefined && Number.isFinite(pleasantness)) {
    activity.pleasantness = Math.max(PLEASANTNESS_MIN, Math.min(PLEASANTNESS_MAX, Math.round(pleasantness)));
    filled.push('pleasantness');
  }

  const typeId = Number(data.activityTypeId);
  if (Number.isFinite(typeId) && typeId > 0) {
    activity.activityTypeId = typeId;
    filled.push('activityTypeId');
  }

  const recurrence = typeof data.recurrence === 'string' ? data.recurrence.trim().toUpperCase() : '';
  if (recurrence === 'R' || recurrence === 'E') {
    activity.recurrence = recurrence;
    filled.push('recurrence');
  }

  const cost = normalizeCost(data.costEuro);
  if (cost) { activity.costEuro = cost; filled.push('costEuro'); }

  const location = normalizeLocation(data.location);
  if (location) { activity.location = location; filled.push('location'); }

  return filled;
}

function markAiFilled(fields: string[]) {
  if (highlightTimer) clearTimeout(highlightTimer);
  aiFilledFields.value = fields;
  showAiReview.value = true;
  // L'evidenziazione è un richiamo, non uno stato permanente: sparisce da
  // sola, il banner resta finché l'utente non lo chiude o salva.
  highlightTimer = setTimeout(() => { aiFilledFields.value = []; }, 8000);
}

/** Micro-feedback tattile su Android; sul web è un no-op silenzioso. */
async function hapticFeedback() {
  try {
    const { Haptics, ImpactStyle } = await import('@capacitor/haptics');
    await Haptics.impact({ style: ImpactStyle.Light });
  } catch {
    /* plugin non disponibile: ininfluente */
  }
}

async function handleMagicInput() {
  const prompt = naturalInput.value.trim();
  if (!prompt || isExtracting.value) return;

  isExtracting.value = true;
  aiNotice.value = null;

  try {
    const { data } = await api.post('/api/llm/prompt', { prompt });
    const filled = applyExtraction(data);

    if (filled.length === 0) {
      // Estrazione vuota: la modale resta aperta col testo dell'utente, che
      // può correggerlo invece di ripartire da zero.
      //
      // Questo ramo parla SOLO della frase, ed è corretto farlo: il backend
      // risponde 200 con i campi nulli unicamente quando il provider ha
      // risposto e non c'era nulla di utile da estrarre. Un guasto tecnico
      // (chiave assente, modello non autorizzato, provider irraggiungibile)
      // arriva ora come 502/503 con il proprio messaggio e finisce nel `catch`
      // qui sotto. Prima i due casi erano indistinguibili e un 401 del provider
      // veniva presentato all'utente come "non ho capito la tua frase".
      aiNotice.value = {
        tone: 'warning',
        text: 'We couldn\'t recognise any activity details in that text. Try saying what you did, '
            + 'when you started and finished, what it cost and how you felt.'
      };
      return;
    }

    markAiFilled(filled);
    // La frase va salvata PRIMA di svuotare la textarea: è quella che il banner
    // mostra in cima alla form per il confronto con i campi compilati.
    lastAiPrompt.value = prompt;
    naturalInput.value = '';
    isModalOpen.value = false;
    void hapticFeedback();

    showToast(
        isValid.value
            ? 'Fields filled by AI — check them and save'
            : 'AI filled some fields — complete the rest and save',
        isValid.value ? 'success' : 'warning'
    );
  } catch (err: unknown) {
    // Guasto tecnico: 502 (provider che risponde male o non risponde) o 503
    // (assistente non configurato su questo ambiente). Il backend manda già un
    // messaggio scritto per l'utente finale e non espone dettagli di provider,
    // chiavi o modelli; `apiErrorMessage` lo preferisce a qualsiasi fallback e
    // copre da sé il caso "server irraggiungibile".
    aiNotice.value = {
      tone: 'error',
      text: apiErrorMessage(
          err,
          'The AI assistant is unavailable right now. Try again, or close this and fill the form yourself.'
      )
    };
  } finally {
    isExtracting.value = false;
  }
}

/* ---------- Save ---------- */

/**
 * Payload esplicito invece dello spread della form: data e orari locali della
 * form non sono campi del contratto, che vuole i due date-time completi.
 *
 * Con gli orari si inviano `startTime`/`endTime` e la durata calcolata (il
 * server la ricalcola e sposta `activityDate` sulla data d'inizio). Senza orari
 * (solo attività legacy) non si inviano affatto: l'update è parziale e lascia
 * gli orari null com'erano, e vale il campo in minuti.
 */
/** Deve restare ≥ `UpdateActivityRequest.CURRENT_FORM_VERSION` del backend. */
const FORM_VERSION = 2;

function buildPayload(): ActivityPayload {
  const payload: ActivityPayload = {
    activityId: isEdit.value ? Number(route.query.id) : undefined,
    name: activity.name,
    details: activity.details,
    pleasantness: activity.pleasantness,
    activityTypeId: activity.activityTypeId,
    recurrence: activity.recurrence,
    costEuro: activity.costEuro,
    location: activity.location,
    durationMins: activity.durationMins,
    // Dichiara al backend che questo form mostra nome e ricorrenza REALI
    // dell'attività. I client precedenti non lo inviano e in modifica
    // precompilavano "name" con il nome della categoria: per loro il backend
    // ignora quei due campi, così non sovrascrivono ciò che il partecipante
    // aveva scritto. Togliere questa riga disattiva la modifica del nome.
    formVersion: FORM_VERSION,
  };
  const current = span.value;
  if (current.ok) {
    payload.startTime = current.startTime;
    payload.endTime = current.endTime;
    payload.durationMins = current.durationMins;
  }
  // Il fuso si dichiara solo quando l'attività nasce: è "dove si trovava il
  // partecipante quando l'ha registrata", e una modifica fatta più tardi da un
  // altro fuso non deve riscriverlo (il backend in modifica lo ignora comunque).
  const zone = deviceTimeZone();
  if (!isEdit.value && zone) {
    payload.timeZone = zone;
  }
  return payload;
}

async function saveActivity() {
  // Accende i messaggi inline, porta il focus sul primo campo invalido e
  // riassume in un toast: prima il pulsante era disabilitato e non succedeva
  // nulla di tutto questo.
  if (!(await validateOnSubmit())) {
    await showToast(errorSummary(errors.value), 'danger');
    return;
  }

  isLoading.value = true;

  try {
    const endpoint = isEdit.value
        ? '/api/activities/update'
        : '/api/activities/create';

    const { data } = await api.post(endpoint, buildPayload());

    if (!data.success) throw new Error(data.message || 'Failed to save');

    showToast('Activity saved successfully!', 'success');
    dismissAiReview();
    resetValidation();

    const activityStore = useActivityStore();
    activityStore.needsRefresh = true;

    // Promemoria "a buco" sull'app Android: una nuova registrazione fa
    // ripartire il conto, quindi il batch locale va riscritto da adesso. Solo
    // in creazione (correggere una voce non è "aver registrato qualcosa"), non
    // atteso e senza errori a schermo: il salvataggio è già riuscito. Sul web è
    // un no-op, lì il conto lo tiene il backend.
    if (!isEdit.value) {
      void syncLocalRemindersFromBackend();
    }

    setTimeout(() => router.push('/home'), 1500);

  } catch (err: unknown) {
    showToast(apiErrorMessage(err, 'Save failed'), 'danger');
  } finally {
    isLoading.value = false;
  }
}

/* ---------- Precompilazione dell'inizio ---------- */

/** Attività registrate in un giorno; un errore vale "nessuna attività". */
async function listActivities(activityDate: string): Promise<Array<{ endTime?: string | null }>> {
  const { data } = await api.post('/api/activities/list', { activityDate });
  return Array.isArray(data?.data) ? data.data : [];
}

/**
 * Propone come inizio la fine dell'ultima attività del giorno, per non dover
 * riscrivere un orario che l'app conosce già. Si guarda anche il giorno prima:
 * il sonno iniziato alle 23:00 finisce stamattina e appartiene a ieri.
 *
 * Non tocca mai un orario scritto dall'utente (o dall'AI): sostituisce solo un
 * suo suggerimento precedente, quando la data cambia.
 */
async function prefillStart(date: string): Promise<void> {
  if (isEdit.value || !isValidDate(date)) return;
  const userOwnsStart = () => !!activity.startTime && activity.startTime !== autoStart.value;
  if (userOwnsStart()) return;

  const [sameDay, previousDay] = await Promise.allSettled([
    listActivities(date),
    listActivities(addDays(date, -1))
  ]);
  const known = [
    ...(sameDay.status === 'fulfilled' ? sameDay.value : []),
    ...(previousDay.status === 'fulfilled' ? previousDay.value : [])
  ];

  // Risposta arrivata dopo un altro cambio di data o dopo che l'utente ha
  // scritto l'orario: non si sovrascrive nulla.
  if (date !== activity.activityDate || userOwnsStart()) return;

  const suggestion = suggestedStartTime(known, date);
  activity.startTime = suggestion ?? '';
  autoStart.value = suggestion;
}

watch(() => activity.activityDate, (date) => { void prefillStart(date); });

/* ---------- Log again ---------- */

async function loadRecentActivities(): Promise<void> {
  try {
    const { data } = await api.get('/api/activities/recent', { params: { limit: 8 } });
    recentActivities.value = Array.isArray(data?.data) ? data.data : [];
  } catch {
    // Scorciatoia: se non arriva, la riga semplicemente non compare.
    recentActivities.value = [];
  }
}

function recentAriaLabel(recent: RecentActivity): string {
  const label = recent.name || recent.activityTypeName;
  const parts = [`Log again: ${label}`];
  if (recent.name) parts.push(recent.activityTypeName);
  if (recent.durationMins) parts.push(`usually ${formatDuration(recent.durationMins)}`);
  return parts.join(', ');
}

/**
 * Ricopia un'attività recente come modello. La piacevolezza NON si tocca: è il
 * dato che cambia ogni volta e va valutato di nuovo, non ereditato. Se l'inizio
 * c'è e la fine no, la fine si ricava dalla durata abituale.
 */
function applyRecent(recent: RecentActivity): void {
  activity.name = recent.name || recent.activityTypeName || '';
  activity.activityTypeId = recent.activityTypeId ?? null;
  activity.recurrence = recent.recurrence === 'R' || recent.recurrence === 'E' ? recent.recurrence : '';
  activity.location = normalizeLocation(recent.location) ?? '';
  activity.details = recent.details || '';
  activity.costEuro = normalizeCost(recent.costEuro) ?? '';

  if (activity.startTime && !activity.endTime && recent.durationMins && recent.durationMins > 0) {
    activity.endTime = addMinutesToTime(normalizedTime(activity.startTime), recent.durationMins) ?? '';
  }

  recentNotice.value = `Filled from “${activity.name}”. Check the times and how it felt, then save.`;
  void hapticFeedback();
}

/* ---------- Lifecycle ---------- */

/** In modifica la form arriva precompilata dai query param della Home. */
function initFromQuery(): void {
  const q = route.query;
  if (!q.id) return;

  const text = (value: unknown): string => (typeof value === 'string' ? value : '');

  activity.name = text(q.name);
  activity.durationMins = q.durationMins ? Number(q.durationMins) : null;
  activity.details = text(q.details);
  activity.pleasantness = q.pleasantness ? Number(q.pleasantness) : 0;
  activity.activityTypeId = q.activityTypeId ? Number(q.activityTypeId) : null;
  activity.recurrence = (text(q.recurrence) as 'R' | 'E' | '') || '';
  activity.costEuro = text(q.costEuro);
  activity.location = (text(q.location) as Location | '') || '';

  const start = text(q.startTime);
  const end = text(q.endTime);
  const queryDate = text(q.activityDate);
  activity.activityDate = dateOf(start) ?? (isValidDate(queryDate) ? queryDate : activity.activityDate);
  activity.startTime = timeOf(start) ?? '';
  activity.endTime = timeOf(end) ?? '';
  isLegacyEdit.value = !activity.startTime || !activity.endTime;
}

// Sincrono, prima del primo render: il watch sulla data non deve scattare per
// l'inizializzazione e la form non deve "lampeggiare" vuota.
initFromQuery();

onMounted(async () => {
  try {
    const res = await api.post('/api/activities/types');
    const data = res.data;
    const types: ActivityType[] = Array.isArray(data) ? data : data.data || [];
    // Il backend ordina per nome; "Other" è il ripiego e va in fondo, non in
    // mezzo alla lista dove verrebbe scelto prima di aver letto le alternative.
    activityTypes.value = [...types].sort(
        (a, b) => Number(a.name === 'Other') - Number(b.name === 'Other')
    );
  } catch (err) {
    console.error('Failed to fetch activity types:', err);
    showToast('Failed to load activity types', 'danger');
  }
});

onMounted(() => {
  if (isEdit.value) return;
  void prefillStart(activity.activityDate);
  void loadRecentActivities();
});

onUnmounted(() => {
  if (highlightTimer) clearTimeout(highlightTimer);
});
</script>


<style scoped>
/* Header */
.title-centered{display:flex;align-items:center;justify-content:center;gap:var(--space-1)}
.title-icon{font-size:1.1rem;color:var(--peach)}
.date-note{font-size:var(--font-sm);color:var(--subtext0);padding-inline-end:var(--space-2)}

/* Inputs / selects */
ion-input,ion-textarea,ion-select{--highlight-color-focused:var(--peach);--border-color:var(--surface2);--border-radius:var(--radius-md)}
ion-item.item-has-focus{--border-color:var(--peach)}
ion-select::part(placeholder){color:var(--overlay1)}

/* Separators */
ion-item{--inner-border-width:0;position:relative;padding-bottom:6px}
ion-item::after{
  content:'';position:absolute;left:0;right:0;bottom:0;height:1px;
  background:color-mix(in srgb,var(--mauve) 30%,transparent);opacity:.9
}
ion-item.item-has-focus::after{background:var(--peach);opacity:1}

/* ╭──────────────────────────────────────────────╮
   │ AI entry point                                │
   ╰──────────────────────────────────────────────╯ */
.ai-assist{margin-bottom:var(--space-5)}

.ai-assist-card{
  display:flex;align-items:center;gap:var(--space-3);
  width:100%;min-height:var(--touch-target);
  padding:var(--space-3) var(--space-4);
  text-align:start;cursor:pointer;
  border:1px solid color-mix(in srgb,var(--peach) 35%,var(--glass-border));
  border-radius:var(--radius-lg);
  background:linear-gradient(
      120deg,
      color-mix(in srgb,var(--peach) 12%,transparent),
      color-mix(in srgb,var(--mauve) 14%,transparent)
  );
  backdrop-filter:blur(var(--glass-blur));
  -webkit-backdrop-filter:blur(var(--glass-blur));
  box-shadow:var(--shadow-sm);
  transition:box-shadow .2s ease,transform .2s ease;
}
.ai-assist-card:hover{box-shadow:var(--shadow-glow)}
.ai-assist-card:active{transform:scale(.99)}
.ai-assist-card:focus-visible{outline:2px solid var(--peach);outline-offset:2px}

.ai-assist-icon{
  display:flex;align-items:center;justify-content:center;flex:0 0 auto;
  width:40px;height:40px;border-radius:50%;
  background:var(--gradient-peach-mauve);color:var(--crust);
}
.ai-assist-icon ion-icon{font-size:20px}

.ai-assist-copy{display:flex;flex-direction:column;gap:2px;min-width:0}
.ai-assist-title{font-size:var(--font-md);font-weight:var(--font-weight-semibold);color:var(--text)}
.ai-assist-sub{font-size:var(--font-sm);line-height:1.35;color:var(--subtext0)}
.ai-assist-chevron{flex:0 0 auto;font-size:18px;color:var(--peach)}

/* Promemoria di revisione post-compilazione */
.ai-review{
  display:flex;align-items:flex-start;gap:var(--space-2);
  margin-top:var(--space-3);padding:var(--space-3);
  border:1px solid color-mix(in srgb,var(--mauve) 45%,transparent);
  border-radius:var(--radius-md);
  background:color-mix(in srgb,var(--mauve) 12%,transparent);
}
.ai-review-icon{flex:0 0 auto;font-size:16px;color:var(--mauve);margin-top:2px}
.ai-review-body{display:flex;flex-direction:column;gap:var(--space-2);flex:1;min-width:0}
.ai-review-text{font-size:var(--font-sm);line-height:1.35;color:var(--text)}

/* Frase inviata all'AI: citazione, non testo di sistema. Il testo lungo va a
   capo e, oltre ~6 righe, scorre invece di allungare la pagina e spingere il
   form fuori schermo. */
.ai-review-prompt{
  padding:var(--space-2) var(--space-3);
  border-inline-start:3px solid var(--mauve);
  border-radius:var(--radius-sm);
  background:var(--surface0);
  max-height:7.5rem;overflow-y:auto;
  overflow-wrap:anywhere;
}
/* Il blocco è focusabile per poterlo scorrere da tastiera: il focus deve
   vedersi (la regola globale copre solo link e bottoni). */
.ai-review-prompt:focus-visible{
  outline:2px solid var(--mauve);outline-offset:2px
}
.ai-review-prompt-label{
  display:block;margin-bottom:var(--space-1);
  font-size:var(--font-xs);letter-spacing:.04em;text-transform:uppercase;
  color:var(--text-muted,var(--subtext0))
}
.ai-review-prompt-text{
  font-size:var(--font-sm);line-height:1.4;font-style:italic;color:var(--text)
}
.ai-review-close{
  display:flex;align-items:center;justify-content:center;flex:0 0 auto;
  background:transparent;border:0;cursor:pointer;color:var(--subtext0);
  border-radius:var(--radius-md);
}
.ai-review-close ion-icon{font-size:18px}
.ai-review-close:focus-visible{outline:2px solid var(--peach);outline-offset:2px}

/* Campi appena compilati dall'AI */
ion-item.glass-input.ai-filled{
  border-color:var(--mauve);
  box-shadow:var(--shadow-glow);
  animation:ai-fill-in .5s ease-out;
}
@keyframes ai-fill-in{
  from{background:color-mix(in srgb,var(--mauve) 22%,transparent)}
  to{background:transparent}
}
@media (prefers-reduced-motion:reduce){
  ion-item.glass-input.ai-filled{animation:none}
  .ai-assist-card{transition:none}
}

/* ╭──────────────────────────────────────────────╮
   │ AI modal                                      │
   ╰──────────────────────────────────────────────╯ */
.ai-modal{--border-radius:var(--radius-lg);--max-width:560px}

.ai-intro{
  margin:0 0 var(--space-4);
  font-size:var(--font-base);line-height:1.45;color:var(--subtext1)
}

.ai-examples{margin-top:var(--space-2)}
.ai-examples-label{
  display:block;margin-bottom:var(--space-2);
  font-size:var(--font-xs);letter-spacing:.04em;text-transform:uppercase;
  color:var(--subtext0)
}
.ai-examples-list{display:flex;flex-wrap:wrap;gap:var(--space-2)}
.ai-example{
  display:inline-flex;align-items:center;gap:var(--space-1);
  min-height:36px;padding:var(--space-2) var(--space-3);
  font-size:var(--font-sm);font-weight:var(--font-weight-medium);
  color:var(--text);cursor:pointer;
  background:var(--glass-bg);
  border:1px solid var(--glass-border);
  border-radius:var(--radius-pill);
}
.ai-example ion-icon{font-size:16px;color:var(--peach)}
.ai-example:hover{border-color:var(--peach);color:var(--peach)}
.ai-example:focus-visible{outline:2px solid var(--peach);outline-offset:2px}

.ai-hint{
  margin:var(--space-4) 0 0;
  font-size:var(--font-sm);line-height:1.4;color:var(--subtext0)
}

.ai-alert{
  display:flex;align-items:flex-start;gap:var(--space-2);
  margin-top:var(--space-4);padding:var(--space-3);
  border-radius:var(--radius-md);
  font-size:var(--font-sm);line-height:1.4;
}
.ai-alert ion-icon{flex:0 0 auto;font-size:18px;margin-top:1px}
.ai-alert--error{
  color:var(--red);
  border:1px solid color-mix(in srgb,var(--red) 45%,transparent);
  background:color-mix(in srgb,var(--red) 10%,transparent);
}
.ai-alert--warning{
  color:var(--yellow);
  border:1px solid color-mix(in srgb,var(--yellow) 45%,transparent);
  background:color-mix(in srgb,var(--yellow) 10%,transparent);
}

.ai-footer ion-toolbar{--background:transparent;--border-width:0}
.ai-actions{
  display:flex;align-items:center;justify-content:flex-end;gap:var(--space-2);
  padding:var(--space-2) var(--space-4) calc(var(--space-2) + env(safe-area-inset-bottom));
}

/* Pleasantness: flex-wrap, così su schermi stretti lo stepper (allargato
   dalla parola della scala, es. "Displeasure (-2)") va a capo sotto
   l'etichetta invece di uscire dallo schermo. */
.pleasantness-container{
  display:flex;justify-content:space-between;align-items:center;
  flex-wrap:wrap;row-gap:var(--space-1);
  width:100%;padding:var(--space-2) 0
}
.stepper-wrapper{display:flex;align-items:center;gap:var(--space-1);margin-left:auto}
.stepper-value{
  min-width:8em;text-align:center;white-space:nowrap;
  font-weight:var(--font-weight-bold);font-size:.95rem
}
.positive{color:var(--ion-color-success)}
.negative{color:var(--ion-color-danger)}

/* ╭──────────────────────────────────────────────╮
   │ Log again                                     │
   ╰──────────────────────────────────────────────╯
   Una sola riga scorrevole in orizzontale: le scorciatoie non devono spingere
   la form sotto la piega su un telefono. */
.recent{margin-bottom:var(--space-4)}
.recent-label{
  display:block;margin-bottom:var(--space-2);
  font-size:var(--font-xs);letter-spacing:.04em;text-transform:uppercase;
  color:var(--subtext0)
}
.recent-list{
  display:flex;gap:var(--space-2);
  overflow-x:auto;padding-bottom:var(--space-1);
  scrollbar-width:thin;-webkit-overflow-scrolling:touch
}
.recent-chip{
  flex:0 0 auto;display:inline-flex;align-items:center;gap:var(--space-1);
  min-height:var(--touch-target);max-width:16rem;
  padding:var(--space-2) var(--space-3);
  font-size:var(--font-sm);font-weight:var(--font-weight-medium);
  color:var(--text);cursor:pointer;
  background:var(--glass-bg);
  border:1px solid var(--glass-border);
  border-radius:var(--radius-pill);
}
.recent-chip ion-icon{flex:0 0 auto;font-size:16px;color:var(--peach)}
.recent-name{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.recent-duration{flex:0 0 auto;color:var(--subtext0);font-size:var(--font-xs)}
.recent-chip:hover{border-color:var(--peach)}
.recent-chip:focus-visible{outline:2px solid var(--peach);outline-offset:2px}

/* ╭──────────────────────────────────────────────╮
   │ Orari                                         │
   ╰──────────────────────────────────────────────╯
   Inizio e fine affiancati: si leggono come un intervallo. Sotto i ~360px
   tornano in colonna per non schiacciare il selettore nativo. */
.time-grid{display:grid;grid-template-columns:1fr 1fr;gap:var(--space-3)}
.time-cell{min-width:0}
@media (max-width:360px){.time-grid{grid-template-columns:1fr}}

.duration-readout{
  display:flex;align-items:center;flex-wrap:wrap;gap:var(--space-1);
  margin:0 0 var(--space-3);padding-inline-start:var(--space-4);
  min-height:1.4em;
  font-size:var(--font-sm);color:var(--subtext1)
}
.duration-readout ion-icon{font-size:16px;color:var(--peach)}
.duration-readout strong{color:var(--text)}
.next-day-note{color:var(--lavender)}
.duration-placeholder{color:var(--subtext0)}
.field-hint{
  margin:calc(-1 * var(--space-2)) 0 var(--space-3);
  padding-inline-start:var(--space-4);
  font-size:var(--font-xs);line-height:1.4;color:var(--subtext0)
}

/* Safe scroll padding (il FAB non c'è più: basta lo spazio di sicurezza) */
.content-safe{padding-bottom:calc(var(--space-6) + env(safe-area-inset-bottom))}
</style>
