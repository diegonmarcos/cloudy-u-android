package com.diegonmarcos.superapp.notificationcenter

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.location.Geocoder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.core.FleetNotify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import com.diegonmarcos.superapp.core.BackgroundNet
import java.net.URL
import java.time.Instant
import java.time.ZoneId

/**
 * The "Weather" badge: current temperature, the day's max/min and the
 * hour-by-hour forecast for today, titled with the place name.
 *
 * A DATA WIDGET, not a keep-alive: an ongoing notification posted with plain
 * notify ([FleetNotify.dataWidgetBuilder]), never startForeground, so Android
 * does not file the app under "running in the background" for it. This service
 * is a short job: post the cached face, fetch, post, schedule the next read
 * ([DataWidgetRuntime.scheduleNext]), stopSelf. Started ONLY by
 * [BadgeServices.ensureAll] from the declaration, or by its own alarm.
 *
 * DATA ROUTE, and why. MET Norway (api.met.no, the model behind yr.no): no
 * API key, only an identifying User-Agent, and ONE `locationforecast/complete`
 * request answers everything — current temp, the day's hourly temps (max/min
 * derived from them) and the probability of precipitation the badge shows as
 * "💧40%". It replaced Open-Meteo, whose free tier is rate-shared and whose
 * page was a developer docs form rather than a forecast. Parsing lives in the
 * pure [WeatherModel]. The position comes from [WeatherLocation]: the
 * persisted fix when fresh, then the system's cached network fix, then ONE
 * single-shot coarse network (Wi-Fi/cell) request; never GPS, never fine, no listener.
 * Fix and forecast are refreshed at most once per 4 h ([WeatherLocation.REFRESH_MS]); a start
 * inside that window re-posts the cached card and asks for nothing. Every fix is persisted
 * and never cleared. The place name comes from
 * Android's own [Geocoder]; when it has no backend the coordinates are shown
 * instead, because a wrong name is worse than an honest number.
 *
 * NOTHING HERE IS ESTIMATED. A failed fetch keeps the previous forecast (also
 * across a restart: it is persisted), never inventing a number. No position at
 * all → the card names the missing permission or provider and offers the fix.
 */
class WeatherBadgeService : Service() {

    private val scope = CoroutineScope(SupervisorJob())
    private val main = Handler(Looper.getMainLooper())
    private val store by lazy { WeatherFixStore(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Switched off: no fetch, no card, no next alarm.
        if (DataWidgetRuntime.retiredIfOff(this, WeatherBadgeService::class.java)) { stopSelf(startId); return START_NOT_STICKY }
        // #1690 the card's "Install Cloud Nav" button: the fleet install starts here (no activity to open yet).
        if (intent?.action == ACTION_INSTALL_NAV) {
            runCatching { com.diegonmarcos.superapp.launcher.AppInstall.start(this, com.diegonmarcos.superapp.location.NavLocation.PKG,
                com.diegonmarcos.superapp.location.NavLocation.LABEL) }
        }
        // The cached face at once (also what a restart or a reboot shows), then the fetch fills it in.
        runCatching { NotifyGate.postCtx(this, NOTIF_ID, build(initialState())) }
        refresh(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Re-fetch on the declared cadence — `refresh_minutes` is a
     *  customization option, so the owner sets how often api.met.no is hit. */
    private fun schedule() = DataWidgetRuntime.scheduleNext(this, WeatherBadgeService::class.java, NOTIF_ID, refreshMs())

    private fun badge(): BadgeDeclaration.Badge? =
        BadgeServices.declared.firstOrNull { it.id == BADGE_ID }

    /** Never sooner than 4 h, whatever an older customization stored. */
    private fun refreshMs(): Long {
        val m = badge()?.let { BadgeCustomization.text(this, it, "refresh_minutes") }
            ?.toLongOrNull() ?: DEFAULT_REFRESH_MIN
        return (m * 60_000L).coerceIn(WeatherLocation.REFRESH_MS, 24 * 60 * 60_000L)
    }

    private fun refresh(startId: Int) {
        scope.launch {
            val state = runCatching { compute() }.getOrElse { initialState() }
            // #1922 the expanded notification shows the same rows as the in-app card (WeatherRows over the day snapshot).
            val snap = runCatching { com.diegonmarcos.superapp.daytimelines.DayRepo.snapshot(this@WeatherBadgeService, allowFetch = true) }.getOrNull()
            main.post {
                // Switched off while the fetch was in flight: the result is dropped, nothing is re-armed.
                if (!DataWidgetRuntime.retiredIfOff(this@WeatherBadgeService, WeatherBadgeService::class.java)) {
                    runCatching { NotifyGate.postCtx(this@WeatherBadgeService, NOTIF_ID, build(state, snap)) }
                    schedule()
                }
                stopSelf(startId)
            }
        }
    }

    /** What to show before the first refresh lands (and after a crash in it): the persisted fix and the last good
     *  forecast, so a restart or a reboot never shows an empty card while a position is known. */
    private fun initialState(): WeatherFace.State = cachedFace(this, store)

    private fun cachedState(fix: WeatherLocation.Fix?): WeatherFace.State.Forecast? = cachedForecast(store, fix)

    private fun compute(): WeatherFace.State {
        // Inside the 4 h window: the cached forecast stands, no location request, no fetch.
        val saved = store.loadForecast()
        val last = store.load()
        if (saved != null && last != null && System.currentTimeMillis() - saved.savedMs in 0 until WeatherLocation.REFRESH_MS)
            cachedState(last)?.let { return it }
        // #1690 the fix is Cloud Nav's, over the fleet IPC door: this app makes no location request of its own.
        val res = WeatherLocation.resolveFromNav(System.currentTimeMillis(), store) {
            com.diegonmarcos.superapp.location.NavLocation.ask(this)
        }
        val fix = (res as? WeatherLocation.Result.Found)?.fix
            ?: return WeatherFace.State.NoLocation((res as WeatherLocation.Result.None).reason)
        val today = runCatching { fetchToday(fix) }
            .onFailure { e -> runCatching { store.saveError(WeatherFixStore.FetchError("${e.javaClass.simpleName}: ${e.message.orEmpty()}".trimEnd(' ', ':'), System.currentTimeMillis())) } }
            .getOrNull()
        // A failed fetch keeps the last good forecast; only a position with no forecast at all is "loading".
        return if (today != null) WeatherFace.State.Forecast(today, fix)
        else cachedState(fix) ?: WeatherFace.State.Loading(coords(fix.lat, fix.lon), fix)
    }

    data class WeatherToday(
        val place: String,
        val lat: Double,
        val lon: Double,
        val forecast: WeatherModel.Forecast,
    )

    /**
     * #2039 (audit #2029 B13) the fetch is BackgroundNet job [JOB_WEATHER_BADGE] (build.json::background_network.jobs: KB per fetch,
     * at most one per 4 h window, metered allowed): refused with no network before any connection, and its bytes are counted in the
     * ledger (Configs > Cache & Data > Data use).
     */
    private fun fetchToday(loc: WeatherLocation.Fix): WeatherToday? {
        val http = BackgroundNet.http(this, URL(WeatherModel.apiUrl(loc.lat, loc.lon)), JOB_WEATHER_BADGE, userInitiated = false)
        val conn = http.connection.apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("User-Agent", WeatherModel.USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        val body = try {
            if (conn.responseCode !in 200..299) {
                store.saveError(WeatherFixStore.FetchError("HTTP ${conn.responseCode} from api.met.no", System.currentTimeMillis()))
                return null
            }
            http.input().bufferedReader().use { it.readText() }
        } finally {
            http.close()
        }
        val f = WeatherModel.parse(body, Instant.now(), ZoneId.systemDefault()) ?: run {
            store.saveError(WeatherFixStore.FetchError("api.met.no answered a body that does not parse as locationforecast", System.currentTimeMillis()))
            return null
        }
        val place = placeName(loc)
        store.saveForecast(WeatherFixStore.Cached(place, loc.lat, loc.lon, body, System.currentTimeMillis()))
        // #2106 on the same cadence: sunrise / sunset (MET Norway) and the marine hours (Open-Meteo Marine) for Notify > Boards > Weather
        // (its Tides / Swell cards and Charts); BackgroundNet job WeatherSea.JOB, best effort, never fails the badge
        com.diegonmarcos.superapp.boards.weather.WeatherSea.refresh(this, loc.lat, loc.lon)
        return WeatherToday(place, loc.lat, loc.lon, f)
    }

    private fun coords(lat: Double, lon: Double) = PlaceName.coords(lat, lon)

    /** City name via [PlaceName] (locality -> subAdmin -> admin -> country, cached); "lat, lon" when unresolved. */
    private fun placeName(loc: WeatherLocation.Fix): String = PlaceName.resolve(this, loc.lat, loc.lon)

    private fun build(state: WeatherFace.State, snap: com.diegonmarcos.superapp.daytimelines.DayRepo.Snapshot? = null): android.app.Notification {
        // #2033 every line the badge posts comes from WeatherBadgeLines, the list Notify > Boards > Weather draws first.
        val lines = WeatherBadgeLines.of(this, state, snap, showHourly(this), System.currentTimeMillis())
        val today = (state as? WeatherFace.State.Forecast)?.today
        val face = lines.face
        val title = face.title
        val text = face.text

        val pinned = BadgeServices.pinned(this, BADGE_ID)
        return FleetNotify.dataWidgetBuilder(this, R.drawable.ic_stat_notify, title, listOf(text), channelId = CHANNEL_ID,
                pinned = pinned, color = 0xFF0A0A0A.toInt(), subText = WeatherBadgeLines.SUB_TEXT_VALUE)
            .let { nb -> BadgeModel.add(nb, face.action?.let { a -> actionPi(a)?.let { BadgeModel.Action(a.name.lowercase(), WeatherFace.iconFor(a), face.actionLabel.orEmpty(), it) } }) }
            .apply { if (pinned) setDeleteIntent(BadgeServices.repostOnDismiss(this@WeatherBadgeService, NOTIF_ID)) }
            // Weather is not sensitive — unlike the Health badge this one may
            // sit on the lockscreen, which is exactly where a forecast helps.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .apply { lines.bigText?.let { setStyle(NotificationCompat.BigTextStyle().bigText(it)) } }
            // #2126 a vertical bar per forecast day, #2143 with the hourly temperature line and the hourly rain bars first, in the notification (and on the Notify card)
            .let { nb -> CardGraphicNotif.attach(this, nb, today?.let { CardGraphic.stack(listOf(WeatherModel.tempChart(it.forecast, ZoneId.systemDefault()), WeatherModel.rainChart(it.forecast, ZoneId.systemDefault()), WeatherModel.graphic(it.forecast, java.time.LocalDate.now()))) }, title, text, lines.bigText ?: text) }
            // Tap = the SOURCE's page for this position, the way Markets opens its ticker page.
            .setContentIntent(BadgeClick.pi(this, BadgeClick.weatherUrl(today?.lat, today?.lon)))
            .let { NotifyGroups.attach(this, it, BADGE_ID) } // #777 group G1
            .build()
            .apply { if (pinned) flags = flags or android.app.Notification.FLAG_NO_CLEAR or android.app.Notification.FLAG_ONGOING_EVENT }
    }

    /** The card's button: where the missing piece is fixed ([WeatherFace.intentFor]). */
    private fun actionPi(a: WeatherFace.Action?): PendingIntent? {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val i = WeatherFace.intentFor(this, a ?: return null)
        return if (a == WeatherFace.Action.RETRY) PendingIntent.getService(this, 3, i, flags)
        else if (i.component?.className == WeatherBadgeService::class.java.name) PendingIntent.getService(this, 4, i, flags)
        else PendingIntent.getActivity(this, a.ordinal + 1, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Weather", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Today's forecast where the device is."
                setShowBadge(false)
            },
        )
    }

    companion object {
        // 7714 is Markets'. Sharing it meant each badge's post REPLACED the
        // other one in the shade (#535).
        const val NOTIF_ID = 7715
        /** #2039 the BackgroundNet job of the forecast fetch (build.json::background_network.jobs). */
        const val JOB_WEATHER_BADGE = "weather-badge"
        /** #1690 starts the fleet install of Cloud Nav (the card's button when it is not installed). */
        const val ACTION_INSTALL_NAV = "com.diegonmarcos.superapp.weather.INSTALL_NAV"
        private const val CHANNEL_ID = "weather_today"
        private const val DEFAULT_REFRESH_MIN = 240L

        /** This badge's id in build.json::ui.notification_center.producers. */
        const val BADGE_ID = "weather_today"

        /** The badge's own `show_hourly` customization (default on). */
        fun showHourly(ctx: android.content.Context): Boolean =
            BadgeServices.declared.firstOrNull { it.id == BADGE_ID }?.let { BadgeCustomization.bool(ctx, it, "show_hourly") } ?: true

        /** The last good forecast for [fix] from the store, null when none is cached or it no longer parses. */
        fun cachedForecast(store: WeatherFixStore, fix: WeatherLocation.Fix?): WeatherFace.State.Forecast? {
            val c = store.loadForecast() ?: return null
            val f = WeatherModel.parse(c.body, Instant.now(), ZoneId.systemDefault()) ?: return null
            return WeatherFace.State.Forecast(WeatherToday(c.place, c.lat, c.lon, f), fix)
        }

        /**
         * What the card shows before (and without) a fetch: the persisted fix and the last good forecast, so a restart or a
         * reboot never shows an empty card while a position is known. #2033 also the state Notify > Boards > Weather draws.
         */
        fun cachedFace(ctx: android.content.Context, store: WeatherFixStore): WeatherFace.State {
            val fix = store.load()
            if (fix == null) {
                // #1690 the position is Cloud Nav's (asked in compute()); before that answer the card says it is looking,
                // or, when Cloud Nav is not even installed, names that at once.
                val r = if (!com.diegonmarcos.superapp.devtools.FleetIpc.hasDoor(ctx, com.diegonmarcos.superapp.location.NavLocation.PKG))
                    WeatherLocation.Reason.NAV_UNAVAILABLE else WeatherLocation.Reason.SEARCHING
                return WeatherFace.State.NoLocation(r)
            }
            return cachedForecast(store, fix) ?: WeatherFace.State.Loading(PlaceName.coords(fix.lat, fix.lon), fix)
        }
    }
}
