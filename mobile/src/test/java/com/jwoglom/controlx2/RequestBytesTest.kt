package com.jwoglom.controlx2

import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.addSegment
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.delete
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.modifySegment
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.newProfile
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.TempRateInput
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.checkTempRate
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.CgmSound
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.CiqNow
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.CiqPlan
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.Day
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SleepPlan
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SleepSlot
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SoundKind
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SoundsNow
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.Volume
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.WeightUnit
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.cgmSoundsRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.ciqPlan
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.maxBasalRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.maxBolusRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.quickBolusRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.sleepPlan
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.snoozeRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.soundsRequest
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.PumpClock
import com.jwoglom.controlx2.shared.bolus.BolusAnswers
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.planBolus
import com.jwoglom.controlx2.shared.bolus.toRequests
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.makeActive
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.Packetize
import com.jwoglom.pumpx2.pump.messages.bluetooth.PumpStateSupplier
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest.NotificationType
import com.jwoglom.pumpx2.pump.messages.request.control.FillCannulaRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest.QuickBolusIncrement
import com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.function.Supplier

/**
 * Every byte that goes to the pump when something about insulin is asked for, as it goes over the air: header, cargo,
 * time, signature and checksum. The strings were written down with pumpX2 1.9.0, before the first change of the
 * library, and are not to be renewed because a test fails: a difference here means that the pump is told something else
 * than before. The library has given the same names other values once already (its kinds of bolus).
 *
 * Three cases changed on purpose, with the strings written down again: a Control-IQ weight and total daily insulin, which
 * are now marked as changed, and the sleep schedules, which are marked with what differs from the schedule before.
 */
class RequestBytesTest {
    private var time: Supplier<Long>? = null
    private var allowed: Supplier<Boolean>? = null

    @Before
    fun aPump() {
        time = PumpStateSupplier.pumpTimeSinceReset
        allowed = PumpStateSupplier.actionsAffectingInsulinDeliveryEnabled
        PumpStateSupplier.pumpTimeSinceReset = Supplier { 461_510_713L }
        PumpStateSupplier.actionsAffectingInsulinDeliveryEnabled = Supplier { true }
    }

    @After
    fun noPump() {
        PumpStateSupplier.pumpTimeSinceReset = time
        PumpStateSupplier.actionsAffectingInsulinDeliveryEnabled = allowed
    }

    private fun wire(message: Message): String =
        Packetize.packetize(message, "abcdefghijklmnop".toByteArray(), 5).joinToString(" ") { p -> p.build().joinToString("") { "%02x".format(it) } }

    private fun check(expected: String, vararg sent: Pair<String, Message>) =
        assertEquals(expected.trimIndent(), sent.joinToString("\n") { (name, message) -> "$name: ${wire(message)}" })

    private fun bolus(name: String, input: BolusInput, cgm: Int = 0, iob: Long = 0, autopop: Boolean = true): Array<Pair<String, Message>> {
        val snapshot = BolusCalcDataSnapshotResponse(false, cgm, iob, 180, 110, 36, true, 10_000, 25_000, 0, false, false, autopop)
        val answers = BolusAnswers(snapshot, LastBGResponse(0, 0, 0), TimeSinceResetResponse(461_510_713, 461_510_713))
        val plan = planBolus(input, GlucoseUnit.MMOL, answers, emptySet(), BolusGate(connected = true, deliveryActions = true))
        val sent = BolusOrder.from(plan, answers)!!.toRequests(10_650)
        return (sent.entries + sent.bolus).map { "$name, ${it.javaClass.simpleName}" to it }.toTypedArray()
    }

    @Test
    fun aBolusOfUnits() = check(
        """
        the smallest, InitiateBolusRequest: 01059e053d320000009a2900000800000000000000000000000000000000000000000000000000000000 00053918821b4372b6d275b2fcea1193f988cfe0ee2b7265ef7daf76
        2.01 u, InitiateBolusRequest: 01059e053dda0700009a2900000800000000000000000000000000000000000000000000000000000000 00053918821b49fc091fb43655710da79681ba135abdb57599c971d1
        4.1 u, InitiateBolusRequest: 01059e053d041000009a2900000800000000000000000000000000000000000000000000000000000000 00053918821b179d2c0dc65b5b06aef55035e99feb5f076baca9bc8b
        a very large one, InitiateBolusRequest: 01059e053d766100009a2900000800000000000000000000000000000000000000000000000000000000 00053918821bc6ee1301a33d662d517a05f03a1a77ac50fe7f1df999
        """,
        *bolus("the smallest", BolusInput(units = "0.05")),
        *bolus("2.01 u", BolusInput(units = "2.01")),
        *bolus("4.1 u", BolusInput(units = "4.1")),
        *bolus("a very large one", BolusInput(units = "24.95")),
    )

    @Test
    fun aBolusForFoodAndGlucose() = check(
        """
        45 g, RemoteCarbEntryRequest: 0005f205212d00013918821b9a293918821b95073c27a80b0e5192bc5045431f899754af9b017680
        45 g, InitiateBolusRequest: 01059e053d941100009a2900000994110000000000002d00000000000000000000000000000000000000 00053918821beb33a341d9a3fadc63549f5701a9a21900bef0f62fab
        a correction, RemoteBgEntryRequest: 0005b60523b6000000013918821b9a293918821b10fb69f8389d4cdeb102f3e12233439e24632686655c
        a correction, InitiateBolusRequest: 01059e053dd00700009a2900000a00000000d00700000000b60000000000000000000000000000000000 00053918821bca44a3ad46d2d14739ef1cc6f3cbac011dd7ce38cce4
        a correction less what is on board, RemoteBgEntryRequest: 0005b60523fa000000013918821b9a293918821b37a7f5051f880c4804fde083b054a66146cbe9508bfd
        a correction less what is on board, InitiateBolusRequest: 01059e053de00b00009a2900000a00000000e00b00000000fa0052030000000000000000000000000000 00053918821b0361016708ad171e55ec5fef4aab1c31307a3de672f0
        both, RemoteBgEntryRequest: 0005b60523b6000000013918821b9a293918821b10fb69f8389d4cdeb102f3e12233439e24632686655c
        both, RemoteCarbEntryRequest: 0005f205212d00013918821b9a293918821b95073c27a80b0e5192bc5045431f899754af9b017680
        both, InitiateBolusRequest: 01059e053d121600009a2900000b941100007e0400002d00b60052030000000000000000000000000000 00053918821bcefabc483313ad2c22bef70dee678ef9583c46c8a34e
        both, the glucose typed, RemoteBgEntryRequest: 0005b60523a2000000003918821b9a293918821ba801bc9f627c96310799bd5512ddf223c7b8af22b5b6
        both, the glucose typed, RemoteCarbEntryRequest: 0005f205210a00013918821b9a293918821b21b076a291d81d7a28529f82bbdce8a59a049a6a32f3
        both, the glucose typed, InitiateBolusRequest: 01059e053d880900009a2900000be8030000a00500000a00a20000000000000000000000000000000000 00053918821b3f80ff969e337e7a8d37a6f8c49c565682d943b50db3
        carbs with a low glucose, RemoteBgEntryRequest: 0005b605234a000000013918821b9a293918821b79a1dfac499b4f403d1714eab827277099e3ca0e5e82
        carbs with a low glucose, RemoteCarbEntryRequest: 0005f205212d00013918821b9a293918821b95073c27a80b0e5192bc5045431f899754af9b017680
        carbs with a low glucose, InitiateBolusRequest: 01059e053dac0d00009a2900000994110000000000002d004a0000000000000000000000000000000000 00053918821b1e34a11bf127480e9f24691451da95782feec407f872
        carbs, and more units than for them, RemoteBgEntryRequest: 0005b60523b6000000013918821b9a293918821b10fb69f8389d4cdeb102f3e12233439e24632686655c
        carbs, and more units than for them, RemoteCarbEntryRequest: 0005f205212d00013918821b9a293918821b95073c27a80b0e5192bc5045431f899754af9b017680
        carbs, and more units than for them, InitiateBolusRequest: 01059e053d701700009a2900000800000000000000002d00b60000000000000000000000000000000000 00053918821bc3e40d9be21de8a16351e5cc7a4fca97a69bb2cf2e31
        """,
        *bolus("45 g", BolusInput(carbs = "45")),
        *bolus("a correction", BolusInput(), cgm = 182),
        *bolus("a correction less what is on board", BolusInput(), cgm = 250, iob = 850),
        *bolus("both", BolusInput(carbs = "45"), cgm = 182, iob = 850),
        *bolus("both, the glucose typed", BolusInput(carbs = "10", glucose = "9.0"), cgm = 126),
        *bolus("carbs with a low glucose", BolusInput(carbs = "45"), cgm = 74),
        *bolus("carbs, and more units than for them", BolusInput(carbs = "45", units = "6"), cgm = 182),
    )

    @Test
    fun aroundABolus() = check(
        """
        permission: 0005a205183918821b3512458b06a99562cbfcfaa44afb289129f908384978
        release: 0005f0051c9a2900003918821b5e2c8211792165e19c8dc0564b548e5ba1dd06e9d0f6
        cancel: 0005a0051c9a2900003918821b945fddfce1c390e8b7bf312dd63528eb06c787a8cabe
        """,
        "permission" to BolusPermissionRequest(),
        "release" to BolusPermissionReleaseRequest(10_650),
        "cancel" to CancelBolusRequest(10_650),
    )

    @Test
    fun basalAndDelivery() = check(
        """
        temp rate, 0 % for 15 min: 0005a4051ea0bb0d0000003918821b4f32a6e9a84bd4427f4bb54c92cfb23ddd7674d3c8bd
        temp rate, 150 % for 2 h 30 min: 0005a4051e4054890096003918821b2d19cf7c847d00824fa133c6a1cf46f6b54f3bc1870f
        temp rate, 250 % for 72 h: 0005a4051e0014730ffa003918821b6f8feb00b9884af916e9b5040000eaceb72f3cde95a0
        stop the temp rate: 0005a605183918821b00277b45fe24c358a61c31454e421e181a0f177b38b7
        stop insulin: 00059c05183918821b19429a51aee21533b6732a48458a37e539d8fa040fff
        resume insulin: 00059a05183918821be1916117a7a5c00042c3c35a725fdf9f120e4d902101
        fill the cannula: 000598051a2c013918821b6460f22fe110b32ce077bf4af079f4179b6b41a014bc
        mode SLEEP_MODE_ON: 0005cc0519013918821bd69dd5f54c1916926a607fc134d66fd98457d7a86794
        mode SLEEP_MODE_OFF: 0005cc0519023918821b85ea538b400844683834695489eed1344c98bf6934ff
        mode EXERCISE_MODE_ON: 0005cc0519033918821bd459987a6148827e22d629c98d08a2ef818234c27b92
        mode EXERCISE_MODE_OFF: 0005cc0519043918821b8874b5bf6c1f99e1e23074092cee3ada347cfcca9ae9
        mode NOT_SUPPORTED_IN_CURRENT_FIRMWARE__STOP_ALL: 0005cc0519053918821b0ccbff0f77471ea320d1040b3000a45eb502cd160c5e
        mode NOT_SUPPORTED_IN_CURRENT_FIRMWARE__START_EATING_SOON: 0005cc0519063918821bce8b1c0dbbc09011dcc39fd88ec902448db73e07e5d9
        mode NOT_SUPPORTED_IN_CURRENT_FIRMWARE__STOP_EATING_SOON: 0005cc0519073918821bcfeadf28f73ccdcec4c746e79954c2a1a6ead3df9014
        """,
        "temp rate, 0 % for 15 min" to checkTempRate(TempRateInput(percent = "0", minutes = "15"), 800).request!!,
        "temp rate, 150 % for 2 h 30 min" to checkTempRate(TempRateInput(percent = "150", hours = "2", minutes = "30"), 800).request!!,
        "temp rate, 250 % for 72 h" to checkTempRate(TempRateInput(percent = "250", hours = "72"), 800).request!!,
        "stop the temp rate" to StopTempRateRequest(),
        "stop insulin" to SuspendPumpingRequest(),
        "resume insulin" to ResumePumpingRequest(),
        "fill the cannula" to FillCannulaRequest(300),
        *SetModesRequest.ModeCommand.values().map { "mode $it" to SetModesRequest(it) }.toTypedArray(),
    )

    @Test
    fun limits() = check(
        """
        maximum bolus 1 u: 000586051ae8033918821b65ec1748cd0fe2872743aec64e2f7c6587acffff9928
        maximum bolus 12.5 u: 000586051ad4303918821bb2d2db9e0343e2669049a75a107146d9e58b54dc8f1a
        maximum bolus 25 u: 000586051aa8613918821bee7ec8c644e0f7c88f6b36e531cfe67195682490a656
        maximum basal 1 u/h: 000588051ce80300003918821b5f53050fdd8b0fd20de9a2d16f89e45f4ac319a7d22b
        maximum basal 4.02 u/h: 000588051cb40f00003918821ba61ee14987ad221739cc9cf9dc1c209525315f77d338
        maximum basal 15 u/h: 000588051c983a00003918821b8380bb696701100d37dc8b45cc2bb905b67cb5f7f01e
        """,
        "maximum bolus 1 u" to maxBolusRequest(1_000),
        "maximum bolus 12.5 u" to maxBolusRequest(12_500),
        "maximum bolus 25 u" to maxBolusRequest(25_000),
        "maximum basal 1 u/h" to maxBasalRequest(1_000),
        "maximum basal 4.02 u/h" to maxBasalRequest(4_020),
        "maximum basal 15 u/h" to maxBasalRequest(15_000),
    )

    @Test
    fun controlIq() {
        val now = CiqNow(enabled = true, weight = 150, unit = WeightUnit.LB, tdi = 40)
        fun plan(p: CiqPlan) = (p as CiqPlan.Ready).request
        check(
            """
            off: 0005ca051e0096000128013918821b3ba3cb5389755d5522bcdc64bd282d867246aec8bfa7
            on: 0005ca051e0196000128013918821b0b318deace5d145cc41b6c8d472c0ca3c31be2e8856d
            weight: 0005ca051e012c010128023918821b19973b64d3d9ee079a3a597fb06aa998f4f91522f259
            daily insulin: 0005ca051e01960001c8043918821b4462b0311bb1b339befa8c2ead9cf8be70fa3fa034ad
            """,
            "off" to plan(ciqPlan(now, enabled = false)),
            "on" to plan(ciqPlan(now.copy(enabled = false), enabled = true)),
            "weight" to plan(ciqPlan(now, weight = 300)),
            "daily insulin" to plan(ciqPlan(now, tdi = 200)),
        )
    }

    @Test
    fun sleep() {
        fun plan(index: Int, on: Boolean, days: Collection<Day>, start: Int, end: Int) = (sleepPlan(index, SleepSlot(false, 0, 0, 0), on, days, start, end) as SleepPlan.Ready).request
        check(
            """
            every night: 0005ce052000017f280586011f3918821b749b35e2c1eebd8901fd37b7741127ecac566d8084ed
            the week: 0005ce052001011f9f0501001f3918821b9f21e1494ae371a10d2c7e749aa1654fcab2cd2aed73
            Sunday: 0005ce052002014000009f05173918821b62111bb031b5c10372c45477ec749d8ba07e5e688b2d
            off: 0005ce05200300002805a401193918821bde8d2061e885288e170eb53f89d6a9dce20db0baa2ad
            """,
            "every night" to plan(0, true, Day.entries, 22 * 60, 6 * 60 + 30),
            "the week" to plan(1, true, Day.entries.take(5), 23 * 60 + 59, 1),
            "Sunday" to plan(2, true, listOf(Day.SUN), 0, 1439),
            "off" to plan(3, false, emptyList(), 1320, 420),
        )
    }

    @Test
    fun quickBolus() = check(
        // The first nine are the captures of Tandem's own app, byte for byte, each from the settings the pump had then.
        """
        DISABLED: 0005d2051f0000f401d007013918821bed687910134ee66b1f2f20d0ffafc266cf7552d0f149
        UNITS_0_5: 0005d2051f0100f401d007013918821bee4aa10e41aaf04c2baaf184f8df5bc34e25375a0558
        UNITS_1_0: 0005d2051f0100e803d007043918821b6cea9f66d08f15dfd5382f6c969fa7d65a901eaecafc
        UNITS_2_0: 0005d2051f0100d007d007043918821bd7a658f2c3a1fd00dd2ed54ef775aa360ac7979ea16c
        UNITS_5_0: 0005d2051f01008813d007043918821ba75186258306d391c8e9794b3f2e0db9318ff18eff4a
        CARBS_2G: 0005d2051f01018813d007083918821b64383917828df5ab692be6f6969bd4c2386986d52193
        CARBS_5G: 0005d2051f010188138813083918821b87e3b8dd4a38cc2a4053e910dc106452e9c4d0410642
        CARBS_10G: 0005d2051f010188131027083918821b475844bcd8f498a21c101092f72d9070729750d6696e
        CARBS_15G: 0005d2051f01018813983a083918821b96c00ef4ef36c4bcdc10267ab0a61aa4138306db7c68
        on at another step: 0005d2051f0100e8038813053918821bc82bcda85622854be08b3df73ca8cc708eb17b663454
        carbs for a button that counts units: 0005d2051f01018813d007023918821bf7b7f3eac8734b0423d704be6f78db83ed8f897b36cb
        and with another step: 0005d2051f0101881388130a3918821b907b8a24ebf354d3a66c9f15327851bafe878d3bdee1
        off, counting carbs: 0005d2051f0001e8031027013918821ba17d478ee0bad896cb2b12bce45847919a7535d4119a
        """,
        "DISABLED" to quickBolusRequest(quick(on = true, 500, 2_000), QuickBolusIncrement.DISABLED),
        "UNITS_0_5" to quickBolusRequest(quick(on = false, 500, 2_000), QuickBolusIncrement.UNITS_0_5),
        "UNITS_1_0" to quickBolusRequest(quick(on = true, 500, 2_000), QuickBolusIncrement.UNITS_1_0),
        "UNITS_2_0" to quickBolusRequest(quick(on = true, 1_000, 2_000), QuickBolusIncrement.UNITS_2_0),
        "UNITS_5_0" to quickBolusRequest(quick(on = true, 2_000, 2_000), QuickBolusIncrement.UNITS_5_0),
        "CARBS_2G" to quickBolusRequest(quick(on = true, 5_000, 15_000, countsCarbs = true), QuickBolusIncrement.CARBS_2G),
        "CARBS_5G" to quickBolusRequest(quick(on = true, 5_000, 2_000, countsCarbs = true), QuickBolusIncrement.CARBS_5G),
        "CARBS_10G" to quickBolusRequest(quick(on = true, 5_000, 5_000, countsCarbs = true), QuickBolusIncrement.CARBS_10G),
        "CARBS_15G" to quickBolusRequest(quick(on = true, 5_000, 10_000, countsCarbs = true), QuickBolusIncrement.CARBS_15G),
        "on at another step" to quickBolusRequest(quick(on = false, 500, 5_000), QuickBolusIncrement.UNITS_1_0),
        "carbs for a button that counts units" to quickBolusRequest(quick(on = true, 5_000, 2_000), QuickBolusIncrement.CARBS_2G),
        "and with another step" to quickBolusRequest(quick(on = true, 5_000, 2_000), QuickBolusIncrement.CARBS_5G),
        "off, counting carbs" to quickBolusRequest(quick(on = true, 1_000, 10_000, countsCarbs = true), QuickBolusIncrement.DISABLED),
    )

    private fun quick(on: Boolean, units: Int, carbs: Int, countsCarbs: Boolean = false) =
        PumpGlobalsResponse(if (on) 1 else 0, units, carbs, if (countsCarbs) 1 else 0, 0, 3, 2, 2, 3, 3, 2, 2)

    @Test
    fun sounds() {
        val now = SoundsNow(button = 3, quickBolus = 1, bolus = 2, reminder = 3, alert = 0, alarm = 2, general = 1)
        check(
            """
            QUICK_BOLUS: 0005e405210000010300020000023918821b9b5866c1dfd10deb760b8ddc80db2b988d8619fda62e
            GENERAL: 0005e405210001000300020000043918821befb9de44d52adf3c9868da5aaed60bc6c19d481feea8
            REMINDER: 0005e405210001010000020000083918821b0c1e564f99885cd084a93558af87245b3070587cb633
            ALERT: 0005e405210001010300020000103918821b71a57b1b22ab19efdda7ab064c88867868774b2c908c
            ALARM: 0005e405210001010300000000203918821b857836b91c3640c207ef8054899712907452ca0d51e9
            vibrate: 0005e405210001010303020000103918821b133a83db92a7532dcb89b2cabfb0847d12d9b8fff592
            CGM VIBRATE: 0005e405210001010300020000803918821bfd66d4971dc522a0edaeeba3caa569fba7f3ffb2a6c7
            CGM BEEP: 0005e405210001010300020002803918821bbc10339ea218a32900c50febc7fca3e9a46dc7d331b6
            CGM HYPO_REPEAT: 0005e405210001010300020003803918821b690fdd6283fe0790c53c4d464134976a6045688e75f3
            snooze off: 0005d4051a00003918821bda9e5fcd3703aee450189b7bb2ec9e93b33ac203c9ef
            snooze 20 min: 0005d4051a01143918821b917b4161144c9bcd7bf6e46f3e0b7e8c2f4bc1eb7181
            """,
            *SoundKind.entries.map { "$it" to soundsRequest(now, it, Volume.HIGH) }.toTypedArray(),
            "vibrate" to soundsRequest(now, SoundKind.ALERT, Volume.VIBRATE),
            *CgmSound.entries.map { "CGM $it" to cgmSoundsRequest(now, it) }.toTypedArray(),
            "snooze off" to snoozeRequest(0),
            "snooze 20 min" to snoozeRequest(20),
        )
    }

    @Test
    fun profiles() {
        val day = SegmentValues(0, 800, 12_000, 110, 54)
        val profile = PumpProfile(3, 1, "Day", true, 300, true, listOf(day, SegmentValues(360, 950, 10_000, 110, 50)))
        check(
            """
            basal of a segment: 0105aa05290301010068013903102700006e003200013918821b8916c27ebebc4084e44560236c924b28 0005647aafc045ff
            a whole segment: 0105aa05290301010086011a044c1d000073002d001f3918821bdb7c7ec8c52ae32da056914571b23ec4 00059625982ee03b
            a new segment: 0105aa0529030100019f05bc028c3c000078003c001f3918821bcdf9fb4550fd097a9098f57e196c94af 0005e31299bab443
            a new profile: 0105e6053b5765656b656e6400000000000000000000e02e0000000020036e0036002c011f05ff013918 0005821b5e6a1593da97f682cc71ba1d69689cf773cb1869e376
            a name of 16 letters: 0105e6053b6162636465666768696a6b6c6d6e6f7000e02e0000000020036e0036002c011f05ff013918 0005821bad70cdd669c96510f3d11fb133be8a55a9680d612db8
            make active: 0005ec051a03013918821b4e16fd7e48f1d2a3bbfb1075fed62d58df88aacddb14
            delete: 0005ae051a03013918821b0046d533f6b2531eba049700d2a543bb88255b575c28
            """,
            "basal of a segment" to profile.modifySegment(1, profile.segments[1].copy(basal = 825)),
            "a whole segment" to profile.modifySegment(1, SegmentValues(390, 1_050, 7_500, 115, 45)),
            "a new segment" to profile.addSegment(SegmentValues(1439, 700, 15_500, 120, 60)),
            "a new profile" to newProfile("Weekend", day, 300),
            "a name of 16 letters" to newProfile("abcdefghijklmnop", day, 300),
            "make active" to profile.makeActive(),
            "delete" to profile.delete(),
        )
    }

    @Test
    fun clockAndAlerts() = check(
        """
        the clock: 0005d6051cc0d5952b3918821b5270ffca16620ee0a1e968e6d16951c73e5bb24dfd33
        clear REMINDER: 0005b8051e0c00000000003918821bb39efb37701d63b068d7468713f62000d8a033ace788
        clear ALERT: 0005b8051e0c00000001003918821b8814d73e5d3c5bbf2161b5d3b74aa8484e4d3dab9861
        clear ALARM: 0005b8051e0c00000002003918821b3330c2065835bf1616e0aac7261053ea7701a7afec0a
        clear CGM_ALERT: 0005b8051e0c00000003003918821b77a45100baadd41abbbe1bf11b899c42dcd4eebd9321
        """,
        "the clock" to PumpClock.request(Instant.parse("2031-03-04T02:11:12Z"), ZoneId.of("Etc/GMT-8")),
        *NotificationType.values().map { "clear $it" to DismissNotificationRequest(it, 12) }.toTypedArray(),
    )
}
