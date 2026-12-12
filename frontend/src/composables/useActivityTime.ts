/**
 * Matematica degli orari di un'attività: funzioni pure, senza stato e senza
 * dipendenze, così da poterle testare in isolamento.
 *
 * Regola di fondo: gli orari sono l'ora "da orologio da parete" del
 * partecipante. Non si passa MAI da `Date`/fusi orari: `new Date('2026-12-03')`
 * è interpretata in UTC e a ovest di Greenwich sposterebbe il giorno. Date e ore
 * restano stringhe (`YYYY-MM-DD`, `HH:mm`, `YYYY-MM-DDTHH:mm:ss`) e i calcoli si
 * fanno in minuti interi.
 */

/** Durata massima di una singola attività accettata dal backend. */
export const MAX_SPAN_MINUTES = 24 * 60;

const DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;
const TIME_PATTERN = /^([01]\d|2[0-3]):([0-5]\d)$/;
const DATE_TIME_PATTERN = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})(?::\d{2}(?:\.\d+)?)?$/;

const pad = (value: number): string => String(value).padStart(2, '0');

/* ───────────────────────────── date (YYYY-MM-DD) ───────────────────────────── */

/** Data di oggi nel fuso del dispositivo, come `YYYY-MM-DD`. */
export function todayIso(now: Date = new Date()): string {
    return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
}

/** `YYYY-MM-DD` sintatticamente valido E esistente (niente 31 febbraio). */
export function isValidDate(value: string | null | undefined): value is string {
    const match = DATE_PATTERN.exec(value ?? '');
    if (!match) return false;
    const [year, month, day] = [Number(match[1]), Number(match[2]), Number(match[3])];
    // `Date.UTC` qui è solo un calendario: nessuna conversione di fuso entra
    // nel risultato, si confrontano i componenti.
    const probe = new Date(Date.UTC(year, month - 1, day));
    return probe.getUTCFullYear() === year
        && probe.getUTCMonth() === month - 1
        && probe.getUTCDate() === day;
}

/** Somma (o sottrae) giorni a una data `YYYY-MM-DD`. */
export function addDays(date: string, days: number): string {
    const [year, month, day] = date.split('-').map(Number);
    const shifted = new Date(Date.UTC(year, month - 1, day + days));
    return `${shifted.getUTCFullYear()}-${pad(shifted.getUTCMonth() + 1)}-${pad(shifted.getUTCDate())}`;
}

/** true se `date` è successiva a `today` (le stringhe ISO si confrontano da sole). */
export function isFutureDate(date: string, today: string = todayIso()): boolean {
    return date > today;
}

/* ──────────────────────────────── ore (HH:mm) ──────────────────────────────── */

export function isValidTime(value: string | null | undefined): value is string {
    return TIME_PATTERN.test(value ?? '');
}

/** "07:30" -> 450. Ritorna null per un orario non valido. */
export function timeToMinutes(value: string): number | null {
    const match = TIME_PATTERN.exec(value);
    return match ? Number(match[1]) * 60 + Number(match[2]) : null;
}

/** 450 -> "07:30"; i valori fuori giornata girano sulle 24 ore. */
export function minutesToTime(minutes: number): string {
    const normalized = ((Math.round(minutes) % MAX_SPAN_MINUTES) + MAX_SPAN_MINUTES) % MAX_SPAN_MINUTES;
    return `${pad(Math.floor(normalized / 60))}:${pad(normalized % 60)}`;
}

/** Orario + minuti, a orologio (23:30 + 90 = 01:00). Null su input non valido. */
export function addMinutesToTime(time: string, minutes: number): string | null {
    const start = timeToMinutes(time);
    if (start === null || !Number.isFinite(minutes)) return null;
    return minutesToTime(start + minutes);
}

/* ─────────────────────── date-time locali (senza fuso) ─────────────────────── */

/** Formato inviato al backend: `YYYY-MM-DDTHH:mm:00`. */
export function toLocalDateTime(date: string, time: string): string {
    return `${date}T${time}:00`;
}

/** Parte `HH:mm` di un date-time ISO locale, o null. */
export function timeOf(value: string | null | undefined): string | null {
    const match = DATE_TIME_PATTERN.exec(value ?? '');
    return match ? match[2] : null;
}

/** Parte `YYYY-MM-DD` di un date-time ISO locale, o null. */
export function dateOf(value: string | null | undefined): string | null {
    const match = DATE_TIME_PATTERN.exec(value ?? '');
    return match ? match[1] : null;
}

/** Minuti assoluti dall'epoca di calendario: serve solo per fare differenze. */
function absoluteMinutes(value: string): number | null {
    const match = DATE_TIME_PATTERN.exec(value);
    if (!match || !isValidDate(match[1])) return null;
    const minutes = timeToMinutes(match[2]);
    if (minutes === null) return null;
    const [year, month, day] = match[1].split('-').map(Number);
    return Date.UTC(year, month - 1, day) / 60000 + minutes;
}

/**
 * Minuti tra due date-time locali. Null se uno dei due non è valido, se la fine
 * non è successiva all'inizio o se l'intervallo supera le 24 ore: sono gli
 * stessi vincoli che il backend applica.
 */
export function minutesBetween(start: string, end: string): number | null {
    const from = absoluteMinutes(start);
    const to = absoluteMinutes(end);
    if (from === null || to === null) return null;
    const diff = to - from;
    return diff > 0 && diff <= MAX_SPAN_MINUTES ? diff : null;
}

/** true se l'attività finisce in un giorno diverso da quello d'inizio. */
export function endsOnLaterDay(start: string | null | undefined, end: string | null | undefined): boolean {
    const startDate = dateOf(start);
    const endDate = dateOf(end);
    return !!startDate && !!endDate && endDate > startDate;
}

/* ──────────────────────────── intervallo del form ──────────────────────────── */

export type SpanResult =
    | {
        ok: true;
        /** `YYYY-MM-DDTHH:mm:00`, pronto per il payload. */
        startTime: string;
        endTime: string;
        durationMins: number;
        /** La fine cade il giorno dopo (es. sonno 23:00–07:00). */
        endsNextDay: boolean;
    }
    | { ok: false; reason: 'incomplete' | 'invalid' | 'zeroLength' | 'tooLong' };

/**
 * Intervallo a partire da data, ora d'inizio e ora di fine come li inserisce il
 * partecipante. Una fine precedente all'inizio significa "il giorno dopo":
 * 23:00–07:00 sono 8 ore di sonno, non -16.
 *
 * Fine UGUALE all'inizio è rifiutata (`zeroLength`) invece di valere 24 ore: è
 * quasi sempre un orario dimenticato o ricopiato, e accettarla metterebbe nel
 * diario un'attività lunga un giorno intero senza che nessuno l'abbia scelta.
 * Di conseguenza con due orari `HH:mm` non si arriva mai a 24 ore; il controllo
 * `tooLong` resta comunque, perché è il vincolo del backend e non deve
 * dipendere da come è fatto l'input.
 */
export function computeSpan(
    date: string | null | undefined,
    start: string | null | undefined,
    end: string | null | undefined
): SpanResult {
    if (!date || !start || !end) return { ok: false, reason: 'incomplete' };
    if (!isValidDate(date) || !isValidTime(start) || !isValidTime(end)) {
        return { ok: false, reason: 'invalid' };
    }

    const startMinutes = timeToMinutes(start) as number;
    const endMinutes = timeToMinutes(end) as number;
    if (endMinutes === startMinutes) return { ok: false, reason: 'zeroLength' };
    const endsNextDay = endMinutes < startMinutes;
    const durationMins = endsNextDay
        ? endMinutes + MAX_SPAN_MINUTES - startMinutes
        : endMinutes - startMinutes;

    if (durationMins > MAX_SPAN_MINUTES) return { ok: false, reason: 'tooLong' };

    return {
        ok: true,
        startTime: toLocalDateTime(date, start),
        endTime: toLocalDateTime(endsNextDay ? addDays(date, 1) : date, end),
        durationMins,
        endsNextDay
    };
}

/* ──────────────────────────────── formattazione ────────────────────────────── */

/** "45 min", "1 h", "1 h 30 min". */
export function formatDuration(mins: number | null | undefined): string {
    if (mins === null || mins === undefined || !Number.isFinite(mins) || mins < 0) return '';
    const total = Math.round(mins);
    const h = Math.floor(total / 60);
    const m = total % 60;
    if (h === 0) return `${m} min`;
    return m === 0 ? `${h} h` : `${h} h ${m} min`;
}

/** "10:00–11:00" a partire da due date-time locali; stringa vuota se mancano. */
export function formatTimeRange(start: string | null | undefined, end: string | null | undefined): string {
    const from = timeOf(start);
    const to = timeOf(end);
    return from && to ? `${from}–${to}` : '';
}

/* ──────────────────────── istanti e fuso del dispositivo ───────────────────── */

const INSTANT_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})$/;

/**
 * Zona IANA del dispositivo (`"Asia/Kolkata"`), o null se non è leggibile.
 *
 * Viene inviata al backend insieme a ogni nuova attività: dice su quale
 * orologio sono stati letti gli orari d'inizio e fine, e permette di mostrare
 * l'ora di registrazione nell'ora del partecipante invece che in quella del
 * server.
 */
export function deviceTimeZone(): string | null {
    try {
        const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
        return typeof zone === 'string' && zone.length > 0 ? zone : null;
    } catch (error) {
        return null;
    }
}

/**
 * `HH:mm` sull'orologio del dispositivo di un ISTANTE assoluto, o null.
 *
 * È l'unica funzione del modulo che passa da `Date`, ed è voluto: qui il
 * valore non è un orario "da parete" ma un istante con il suo fuso
 * (`2026-12-08T17:57:19Z`), e convertirlo nell'ora locale è esattamente quello
 * che serve. Per questo accetta SOLO stringhe con `Z` o con un offset
 * esplicito: un date-time senza fuso verrebbe interpretato come locale e
 * restituito tale e quale, nascondendo l'errore.
 */
export function localTimeOfInstant(instant: string | null | undefined): string | null {
    if (!instant || !INSTANT_PATTERN.test(instant)) return null;
    const date = new Date(instant);
    if (Number.isNaN(date.getTime())) return null;
    return `${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

/* ─────────────────────────── precompilazione inizio ────────────────────────── */

/**
 * Orario da proporre come inizio della prossima attività del giorno `date`: la
 * fine più tarda tra le attività note che termina proprio in quel giorno.
 *
 * Si considerano le fini che cadono IN `date`, comprese quelle di un'attività
 * partita il giorno prima (il sonno iniziato alle 23:00 finisce alle 07:00 di
 * oggi). Se l'ultima attività sconfina nel giorno dopo la giornata è chiusa e
 * non si propone nulla: un inizio alle 07:00 di `date` sarebbe sbagliato.
 */
export function suggestedStartTime(
    activities: ReadonlyArray<{ endTime?: string | null }>,
    date: string
): string | null {
    let latest: string | null = null;
    for (const activity of activities) {
        const end = activity.endTime;
        if (!end || !timeOf(end)) continue;
        if (latest === null || end > latest) latest = end;
    }
    if (latest === null || dateOf(latest) !== date) return null;
    return timeOf(latest);
}
