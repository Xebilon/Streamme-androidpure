package app.streamme.core

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** What versions of StreamMe there are, and where they can be fetched. */
object Releases {
    const val REPO = "Xebilon/Streamme-androidpure"
    const val PAGE = "https://github.com/$REPO/releases/latest"
    /** the list and the newest app as plain files: made with each release by .github/updates.sh */
    private const val FILES = "https://raw.githubusercontent.com/$REPO/updates/"
    /** the second one answers only 60 times an hour for each internet address, and a mobile network or VPN shares one among many people */
    val LISTS = listOf(FILES + "releases.json", "https://api.github.com/repos/$REPO/releases?per_page=12")

    class Release(val build: Int, val version: String, val notes: String, val url: String, val file: String, val size: Long) {
        /** the places to fetch it from, in turn */
        val from: List<String> get() = listOf(url, FILES + file)
    }
    private val NUMBER = Regex("[0-9]+"); private val NAME = Regex("StreamMe\\s+(?!build\\b)(\\S+)", RegexOption.IGNORE_CASE)

    fun read(answer: Any?): List<Release> = answer.asList().map { it.asMap() }.filter { it["draft"] != true && it["prerelease"] != true }.mapNotNull { r ->
        val n = NUMBER.find(r.str("tag_name"))?.value?.toIntOrNull() ?: return@mapNotNull null
        val a = r["assets"].asList().map { it.asMap() }.firstOrNull { it.str("name").endsWith(".apk", true) && it.str("browser_download_url").startsWith("https://github.com/$REPO/") } ?: return@mapNotNull null
        Release(n, NAME.find(r.str("name"))?.groupValues?.get(1) ?: "build $n", r.str("body"), a.str("browser_download_url"), a.str("name").replace(Regex("[^\\w.-]"), "_"), a.long("size"))
    }.sortedByDescending { it.build }

    /** All versions, the newest first. When no place answers, what went wrong at the first one. */
    suspend fun list(http: Http): List<Release> {
        var wrong: Exception? = null
        for (a in LISTS) try { read(http.get(a) { JsonReader(it).value() }).let { if (it.isNotEmpty()) return it } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (wrong == null) wrong = e }
        throw wrong ?: java.io.IOException("No versions")
    }

    /** in words for the screen */
    fun why(e: Exception): String = when {
        e is HttpStatus && e.code in listOf(403, 429) -> "GitHub says no to your network for now (error ${e.code}). This can happen with a VPN or mobile data. Try again later, or on another network."
        e is HttpStatus -> "GitHub answered with error ${e.code}. Try again later."
        e is UnknownHostException -> "GitHub’s address wasn’t found. Check the internet connection. A VPN, private DNS or ad blocker can also be in the way."
        e is SSLException -> "There was no secure connection to GitHub. Check that this device’s date and time are right."
        e is SocketTimeoutException -> "GitHub didn’t answer in time. Try again in a moment."
        else -> "The connection to GitHub was broken off. Try again in a moment."
    }
}
