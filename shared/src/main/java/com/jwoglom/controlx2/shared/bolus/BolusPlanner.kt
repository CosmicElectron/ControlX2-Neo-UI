package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.real
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcCondition
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcDecision
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalculatorBuilder
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** The smallest bolus the pump gives. */
const val MIN_BOLUS_UNITS = 0.05

/** A glucose that was measured counts for the calculation for this long. The pump's own rule. */
private val ENTERED_GLUCOSE_COUNTS_FOR: Duration = Duration.ofMinutes(15)

/** How far the pump's clock may run ahead of the phone's before its times mean nothing. */
private val CLOCK_SLACK: Duration = Duration.ofMinutes(5)

/** What a glucose meter can show, in mg/dL. Anything else is a slip of the finger. */
private val PLAUSIBLE_GLUCOSE = 20..600

/** The library takes a glucose from the pump only in this range. Outside of it, it gives no dose at all, not even for the carbs. */
private val USABLE_EARLIER_GLUCOSE = 40..400

/**
 * What the user has typed, letter for letter as it stands on the screen. Blank means "not typed".
 *
 * What the app fills in by itself (the calculated dose, the sensor's glucose) never goes in here. Reading that back as
 * if it had been typed is how a typed glucose used to get lost.
 */
data class BolusInput(val units: String = "", val carbs: String = "", val glucose: String = "") {
    val isEmpty: Boolean get() = units.isBlank() && carbs.isBlank() && glucose.isBlank()
}

/** What a field says once it is read. A field that cannot be read is never taken for an empty one or for zero. */
sealed interface Typed<out T> {
    data object Nothing : Typed<kotlin.Nothing>
    data class Value<T>(val value: T) : Typed<T>
    data object Unreadable : Typed<kotlin.Nothing>

    fun orNull(): T? = (this as? Value)?.value
}

fun readUnits(text: String): Typed<Double> = when {
    text.isBlank() -> Typed.Nothing
    else -> text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { Typed.Value(it) } ?: Typed.Unreadable
}

/** The pump takes whole grams, so 12.5 counts as 13. */
fun readCarbs(text: String): Typed<Int> = when {
    text.isBlank() -> Typed.Nothing
    else -> text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..999.0 }?.let { Typed.Value(it.roundToInt()) } ?: Typed.Unreadable
}

/** A typed glucose in mg/dL, which is what the pump always gets. [text] is in the user's own unit. */
fun readGlucose(text: String, unit: GlucoseUnit): Typed<Int> {
    if (text.isBlank()) return Typed.Nothing
    val number = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: return Typed.Unreadable
    val mgdl = GlucoseConverter.convert(number, unit, GlucoseUnit.MGDL).takeIf { abs(it) < 100_000 }?.roundToInt() ?: return Typed.Unreadable
    return if (mgdl in PLAUSIBLE_GLUCOSE) Typed.Value(mgdl) else Typed.Unreadable
}

/** The glucose the calculation uses, and where it is from. */
sealed interface BolusGlucose {
    val mgdl: Int

    data class ByHand(override val mgdl: Int) : BolusGlucose
    data class Sensor(override val mgdl: Int) : BolusGlucose

    /** Typed on the pump or with an earlier bolus, less than 15 minutes ago. */
    data class Earlier(override val mgdl: Int, val at: Instant) : BolusGlucose
}

/** The pump's three answers a dose is worked out from. */
data class BolusAnswers(
    val snapshot: BolusCalcDataSnapshotResponse? = null,
    val lastGlucose: LastBGResponse? = null,
    val timeSinceReset: TimeSinceResetResponse? = null,
    /** What the pump's clock showed when it answered. */
    val pumpTime: PumpTime? = null,
) {
    val complete: Boolean get() = snapshot != null && lastGlucose != null && timeSinceReset != null
}

enum class CorrectionKind(internal val condition: BolusCalcCondition) {
    /** Above target: insulin on top of the carbs. */
    MORE(BolusCalcCondition.POSITIVE_BG_CORRECTION),

    /** Below target: less than the carbs alone would need. */
    LESS(BolusCalcCondition.NEGATIVE_BG_CORRECTION),

    /** So far below target that nothing is left of it. */
    NONE_AT_ALL(BolusCalcCondition.SET_ZERO_INSULIN),
}

/** What the glucose and the insulin on board change about the dose for the carbs. */
data class Correction(
    val kind: CorrectionKind,
    /** How much it adds, or takes away when negative, if it is used. */
    val units: Double,
    /** The user has switched it off. */
    val declined: Boolean,
)

/** Why this dose cannot be given, the most basic reason first. */
enum class BolusProblem {
    PUMP_TOO_OLD,
    DELIVERY_ACTIONS_OFF,
    NOT_CONNECTED,
    WAITING_FOR_PUMP,
    CARBS_UNREADABLE,
    GLUCOSE_UNREADABLE,
    UNITS_UNREADABLE,

    /** The profile on the pump has no usable target, correction factor or carb ratio. */
    PROFILE_INCOMPLETE,

    /** Carbs are typed, but the pump's profile does not count carbs, so they would silently be left out. */
    CARBS_OFF_ON_PUMP,
    NOTHING_ENTERED,

    /** The calculation comes to no insulin. */
    NOTHING_NEEDED,
    TOO_SMALL,
    TOO_LARGE,
}

/** Everything outside the calculation that decides whether a bolus can be given at all. */
data class BolusGate(
    val connected: Boolean,
    val deliveryActions: Boolean,
    /** False only when the pump has said that its software is older than remote boluses. */
    val pumpTakesBoluses: Boolean = true,
    /** The pump has answered everything since the last time it was asked. */
    val fresh: Boolean = true,
)

/** A dose worked out: what would be sent, and everything the screen says about it. */
data class BolusPlan(
    /** What would be sent. */
    val parameters: BolusParameters,
    val breakdown: BolusCalcUnits,
    val conditions: Set<BolusCalcCondition>,
    /** What the calculator says, whether or not the user has typed a dose over it. */
    val calculated: BolusCalcUnits,
    val isTyped: Boolean,
    val glucose: BolusGlucose?,
    val correction: Correction?,
    val problem: BolusProblem?,
    /** The unit a typed glucose is in. */
    val unit: GlucoseUnit,
) {
    val units: Double get() = parameters.units
}

/**
 * The last glucose the pump knows of, made fit for the library, or an empty one when it is too old to count or not of use.
 *
 * The library compares the pump's clock with real time, but the pump sends its wall clock. In Singapore that made a value
 * from eight hours ago look current.
 */
private fun fitLastGlucose(response: LastBGResponse, pumpTime: PumpTime?, now: Instant, zone: ZoneId): Pair<LastBGResponse, Instant?> {
    val none = LastBGResponse(0, 0, 0) to null
    if (response.bgValue !in USABLE_EARLIER_GLUCOSE) return none
    val at = pumpTime.real(response.bgTimestampInstant, zone)
    val age = Duration.between(at, now)
    if (age >= ENTERED_GLUCOSE_COUNTS_FOR || age < CLOCK_SLACK.negated()) return none
    // The library looks at the real clock itself, so the age is what has to survive, not the time.
    val asReal = Instant.now().minus(if (age.isNegative) Duration.ZERO else age)
    return LastBGResponse(Dates.fromInstantToJan12008EpochSeconds(asReal), response.bgValue, if (response.bgSource == null) 0 else response.bgSourceId) to at
}

private fun BolusCalculatorBuilder.decide(declined: Set<CorrectionKind>): BolusCalcDecision =
    build().parse(*declined.map { it.condition }.toTypedArray())

/** Works out the dose. Needs all of [answers]; without them there is no plan. */
fun planBolus(
    input: BolusInput,
    unit: GlucoseUnit,
    answers: BolusAnswers,
    declined: Set<CorrectionKind>,
    gate: BolusGate,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): BolusPlan? {
    val snapshot = answers.snapshot ?: return null
    val (lastGlucose, lastGlucoseAt) = fitLastGlucose(answers.lastGlucose ?: return null, answers.pumpTime, now, zone)

    val units = readUnits(input.units)
    val carbs = readCarbs(input.carbs)
    val glucose = readGlucose(input.glucose, unit)

    fun calculator(typedUnits: Double?) = BolusCalculatorBuilder().apply {
        onBolusCalcDataSnapshotResponse(snapshot)
        onLastBGResponse(lastGlucose)
        setInsulinUnits(typedUnits)
        setCarbsValueGrams(carbs.orNull() ?: 0)
        setGlucoseMgdl(glucose.orNull())
    }

    val byCalculator = calculator(null)
    val calculated = byCalculator.decide(declined)
    val ifAccepted = byCalculator.decide(emptySet())
    val used = units.orNull()?.let { calculator(it).decide(declined) } ?: calculated

    val usedGlucose = byCalculator.glucoseMgdl.orElse(null)
    val parameters = BolusParameters(used.units.total, byCalculator.carbsValueGrams.orElse(0), usedGlucose ?: 0)

    val kind = CorrectionKind.values().firstOrNull { it.condition in ifAccepted.conditions }
    val correction = kind?.let {
        Correction(it, round2(ifAccepted.units.total - ifAccepted.units.fromCarbs), declined = it in declined)
    }

    val problem = when {
        !gate.pumpTakesBoluses -> BolusProblem.PUMP_TOO_OLD
        !gate.deliveryActions -> BolusProblem.DELIVERY_ACTIONS_OFF
        !gate.connected -> BolusProblem.NOT_CONNECTED
        !gate.fresh || !answers.complete -> BolusProblem.WAITING_FOR_PUMP
        carbs is Typed.Unreadable -> BolusProblem.CARBS_UNREADABLE
        glucose is Typed.Unreadable -> BolusProblem.GLUCOSE_UNREADABLE
        units is Typed.Unreadable -> BolusProblem.UNITS_UNREADABLE
        units is Typed.Value -> limitProblem(units.value, snapshot)
        !snapshot.carbEntryEnabled && (carbs.orNull() ?: 0) > 0 -> BolusProblem.CARBS_OFF_ON_PUMP
        calculated.conditions.any { it is BolusCalcCondition.FailedSanityCheck } -> BolusProblem.PROFILE_INCOMPLETE
        used.units.total == 0.0 && (carbs.orNull() ?: 0) == 0 && glucose is Typed.Nothing -> BolusProblem.NOTHING_ENTERED
        used.units.total == 0.0 -> BolusProblem.NOTHING_NEEDED
        else -> limitProblem(used.units.total, snapshot)
    }

    return BolusPlan(
        parameters = parameters,
        breakdown = used.units,
        conditions = used.conditions,
        calculated = calculated.units,
        isTyped = units is Typed.Value,
        glucose = usedGlucose?.let {
            when {
                glucose is Typed.Value -> BolusGlucose.ByHand(it)
                snapshot.correctionFactor > 0 && snapshot.isAutopopAllowed -> BolusGlucose.Sensor(it)
                else -> BolusGlucose.Earlier(it, lastGlucoseAt ?: now)
            }
        },
        correction = correction,
        problem = problem,
        unit = unit,
    )
}

/** The pump's largest single bolus. 25 u, the hardware's own limit, as long as it is not known. */
fun maxBolusUnits(snapshot: BolusCalcDataSnapshotResponse?): Double =
    InsulinUnit.from1000To1(snapshot?.maxBolusAmount?.toLong() ?: 25_000L)

private fun limitProblem(units: Double, snapshot: BolusCalcDataSnapshotResponse): BolusProblem? = when {
    units < MIN_BOLUS_UNITS -> BolusProblem.TOO_SMALL
    units >= maxBolusUnits(snapshot) -> BolusProblem.TOO_LARGE
    else -> null
}

internal fun round2(value: Double): Double = Math.round(value * 100) / 100.0
