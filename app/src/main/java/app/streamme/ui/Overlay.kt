package app.streamme.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import app.streamme.AppModel
import app.streamme.core.Kind
import app.streamme.core.Programme

enum class Page(val title: String) { HOME("Home"), LIVE("Live TV"), GUIDE("TV Guide"), MOVIES("Movies"), SERIES("Series"), LIST("My List") }

/** Everything that opens on top of a page. */
sealed interface Overlay {
    class Details(val key: String) : Overlay
    class Versions(val key: String) : Overlay
    class TitleMenu(val key: String) : Overlay
    class ChannelMenu(val key: String) : Overlay
    class ChannelVersions(val key: String) : Overlay
    class Lists(val key: String) : Overlay
    class CatchUp(val key: String) : Overlay
    class About(val channel: String, val programme: Programme) : Overlay
    class Categories(val page: String, val kind: Kind) : Overlay
    class SortAndFilter(val kind: Kind) : Overlay
    class CountryPicker(val first: Boolean) : Overlay
    class AskPin(val why: String, val then: (String) -> Unit) : Overlay
    class NewPin(val then: () -> Unit = {}) : Overlay
    class EditProfile(val id: String?) : Overlay
    class SendToTv(val address: String, val code: String) : Overlay
    class Reading(val title: String, val what: String) : Overlay
    class SameAs(val key: String) : Overlay
    class OwnGuidePicker(val key: String) : Overlay
    class EditList(val id: String) : Overlay
    class GuideSearch(val query: String = "") : Overlay
    class BigFilm(val key: String, val version: String, val from: Double?) : Overlay
    class Reminder(val about: Map<*, *>, val counts: Boolean) : Overlay
    class Settings(val section: String? = null) : Overlay
    data object Ask : Overlay
    data object OwnGuideSetup : Overlay
    data object SecondProvider : Overlay
    data object SubtitleSites : Overlay
    data object FindTv : Overlay
    data object PairCode : Overlay
    data object Report : Overlay
    data object Tour : Overlay
    data object Menu : Overlay
    data object WhoIsWatching : Overlay
    data object Profiles : Overlay
    data object HomeRows : Overlay
    data object SetupFromPhone : Overlay
    data object Downloads : Overlay
    data object Recordings : Overlay
    data object Update : Overlay
    data object Search : Overlay
}

@Composable
fun Overlays(app: AppModel) {
    for (o in app.overlays.toList()) key(o) {
        val close = { app.close(o) }
        when (o) {
            is Overlay.Details -> Details(o.key, close)
            is Overlay.Versions -> VersionPicker(o.key, close)
            is Overlay.TitleMenu -> TitleMenu(o.key, close)
            is Overlay.ChannelMenu -> ChannelMenu(o.key, close)
            is Overlay.ChannelVersions -> ChannelVersions(o.key, close)
            is Overlay.Lists -> ListPicker(o.key, close)
            is Overlay.CatchUp -> CatchUpList(o.key, close)
            is Overlay.About -> ProgrammeInfo(o.channel, o.programme, close)
            is Overlay.Categories -> CategoryPicker(o.page, o.kind, close)
            is Overlay.SortAndFilter -> SortAndFilter(o.kind, close)
            is Overlay.CountryPicker -> CountryPicker(o.first, close)
            is Overlay.AskPin -> PinWindow(o.why, true, close) { o.then(it) }
            is Overlay.NewPin -> PinWindow("Choose a PIN of 4 digits", false, close) { app.setPin(it); app.toast("The PIN is set"); o.then() }
            is Overlay.EditProfile -> EditProfile(o.id, close)
            is Overlay.SendToTv -> SendToTv(o.address, o.code, close)
            is Overlay.Reading -> Reading(o.title, o.what, close)
            Overlay.Menu -> AccountMenu(close)
            is Overlay.Settings -> Settings(o.section, close)
            is Overlay.SameAs -> SameAs(o.key, close)
            is Overlay.OwnGuidePicker -> OwnGuidePicker(o.key, close)
            is Overlay.EditList -> EditList(o.id, close)
            is Overlay.GuideSearch -> GuideSearch(o.query, close)
            is Overlay.BigFilm -> BigFilm(o, close)
            is Overlay.Reminder -> ReminderWindow(o.about, o.counts, close)
            Overlay.Ask -> AskWindow(close)
            Overlay.OwnGuideSetup -> OwnGuideSetup(close)
            Overlay.SecondProvider -> SecondProvider(close)
            Overlay.SubtitleSites -> SubtitleSites(close)
            Overlay.FindTv -> FindTv(close)
            Overlay.PairCode -> PairCode(close)
            Overlay.Report -> ReportWindow(close)
            Overlay.Tour -> Tour(close)
            Overlay.WhoIsWatching -> WhoIsWatching(close)
            Overlay.Profiles -> ManageProfiles(close)
            Overlay.HomeRows -> HomeRowsEditor(close)
            Overlay.SetupFromPhone -> SetupFromPhone(close)
            Overlay.Downloads -> DownloadsWindow(close)
            Overlay.Recordings -> RecordingsWindow(close)
            Overlay.Update -> UpdateWindow(close)
            Overlay.Search -> Typing("Search movies, series and channels", app.query, onClose = close, below = { RecentSearches { app.query = it; close() } }) { app.query = it.trim(); close() }
        }
    }
}
