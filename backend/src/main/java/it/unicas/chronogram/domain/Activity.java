package it.unicas.chronogram.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A single logged activity. Maps the {@code activity} table.
 */
@Entity
@Table(name = "activity")
@Getter
@Setter
@NoArgsConstructor
public class Activity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "activity_id")
    private Integer id;

    /** Free-text name the participant gave to the activity ("Breakfast"). */
    @Column(length = 150)
    private String name;

    /** Optional free-text notes. */
    @Column(length = 500)
    private String details;

    /**
     * Per-activity recurrence chosen by the participant: {@code "R"} routinary,
     * {@code "E"} exceptional. Distinct from {@link ActivityType#getRoutinary()},
     * which is a property of the category, not of this occurrence.
     */
    @Column(length = 1)
    private String recurrence;

    @Column(name = "activity_date", nullable = false)
    private LocalDate activityDate;

    /**
     * Participant's local wall-clock start, stored as-is (no time-zone
     * conversion). Null for activities logged with a duration only, including
     * every row created before V9.
     */
    @Column(name = "start_time")
    private LocalDateTime startTime;

    /** Local wall-clock end; set together with {@link #startTime} or not at all. */
    @Column(name = "end_time")
    private LocalDateTime endTime;

    @Column(name = "duration_mins")
    private Integer durationMins;

    private Integer pleasantness;

    @Column(length = 100)
    private String location;

    @Column(name = "cost_euro", precision = 7, scale = 2)
    private BigDecimal costEuro;

    @Column(name = "user_id", nullable = false)
    private Integer userId;

    /** Owning activity type; loaded lazily and exposed through the DTO layer. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "activity_type_id", nullable = false)
    private ActivityType activityType;

    /**
     * IANA zone of the participant's device when the activity was logged
     * ({@code "Asia/Kolkata"}). Null for rows created before V10 and for
     * clients that do not send it; never back-filled. It is the clock
     * {@link #startTime} / {@link #endTime} were read on, and what turns the
     * server-stamped {@link #createdAt} into the participant's local time.
     */
    @Column(name = "time_zone", length = 64)
    private String timeZone;

    /** Stamped by the server, in the server's zone (see {@code TimeZones}). */
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
