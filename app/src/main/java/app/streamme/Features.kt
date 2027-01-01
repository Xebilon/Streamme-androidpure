package app.streamme

/** One thing that can be turned off. [needs]: only works with that other one on. */
class Feature(val id: String, val section: String, val name: String, val about: String, val beta: Boolean = false, val on: Boolean = true, val needs: String? = null, val only: String = "")

/** Every feature with a switch in Settings. The names are the ones the player and older backups use. */
object Features {
    fun all(tv: Boolean): List<Feature> = LIST.filter { it.only.isEmpty() || (it.only == "tv") == tv }
    fun byId(id: String): Feature? = LIST.firstOrNull { it.id == id }
    fun default(f: Feature, tv: Boolean) = if (f.id == "frameRate") tv else f.on

    private val LIST = listOf(
        Feature("verSwitch", "player", "Switch version by itself", "When a channel or film won’t start or freezes, StreamMe tries another version of it and tells you which."),
        Feature("skipIntro", "player", "Skip intro and recap", "A Skip button during an episode’s intro or recap, and the next episode’s countdown when the credits start. The times come from TheIntroDB, a free shared database; episodes it doesn’t know get no button."),
        Feature("autoNext", "player", "Next episode by itself", "When an episode ends, the next one starts after a short countdown."),
        Feature("pauseLive", "player", "Pause live TV", "On channels with catch-up from your provider: pause and carry on from there, or go back about 30 seconds with Rewind. Back returns to live."),
        Feature("liveBar", "player", "Live TV bar", "On channels with catch-up, the player’s bar is the programme that’s on. Drag it (or press Left and Right) to go back in the programme, and to the end to return to live.", beta = true, needs = "pauseLive"),
        Feature("scenePreview", "player", "Pictures while you drag", "While you drag the bar, a small picture shows that part of the film, episode or programme. It uses a second connection, so it only works on accounts that allow two or more streams at once.", beta = true),
        Feature("subSearch", "player", "Find subtitles on the internet", "In the player’s subtitle menu: look for subtitles on SubDL, with OpenSubtitles as the backup, for films and episodes without the ones you want. You add your own free accounts (StreamMe has none there). Turning it on opens the setup.", beta = true, on = false),
        Feature("playOnTv", "player", "Play on your TV", "Send what you’re watching on your phone to StreamMe on an Android TV box on the same home network, and carry on there. The first time, you type a code the TV shows.", beta = true),
        Feature("multiView", "player", "Multi-view", "Two to four channels at once, from Live TV. Each picture is its own stream, so it needs an account that allows that many at once (a second provider’s streams count too). The picture with the frame has the sound.", beta = true),
        Feature("watchNext", "player", "Continue watching on the home screen", "Films and episodes you stopped part of the way through show in the Android TV / Google TV home screen’s Continue watching row, and open where you left off.", beta = true, only = "tv"),
        Feature("pip", "player", "Picture-in-picture", "Keep watching in a small window while you use other apps."),
        Feature("cast", "player", "Cast to a Chromecast", "A Cast button in the player and on films. The Chromecast plays it from your provider over your Wi-Fi; no account needed. MKV and AVI files can’t be cast.", beta = true, only = "touch"),
        Feature("gestures", "player", "Swipe and double-tap", "In the player: swipe up or down on the left for brightness and on the right for volume, and double-tap the sides to skip 10 seconds.", only = "touch"),
        Feature("touchLock", "player", "Touch lock", "A lock button in the player, so a pocket or small hands can’t pause or skip.", only = "touch"),
        Feature("sleep", "player", "Sleep timer", "Stops playback after a while, or at the end of the film or episode."),
        Feature("speed", "player", "Playback speed", "Watch films and episodes slower or faster."),
        Feature("sync", "player", "Sound and subtitle sync", "Move the sound or the subtitles earlier or later when they’re out of step. Remembered per channel, film and series.", beta = true),
        Feature("streamInfo", "player", "Stream info", "Shows the picture size, codecs, sound and bitrate of what’s playing."),
        Feature("picMemory", "player", "Remember the picture per title", "When you change the picture (Fit, Zoom…) in the player, it’s kept for that channel, film or series.", beta = true),
        Feature("frameRate", "player", "Match the frame rate", "Switches the screen to the video’s own frame rate (for example 50 Hz for European TV), so movement is smooth. The screen can go black for a moment when it switches."),
        Feature("langMemory", "player", "Remember languages", "Picks the audio and subtitle languages you chose last time."),
        Feature("passthrough", "player", "Dolby and DTS passthrough", "Sends Dolby and DTS sound untouched to a soundbar or receiver that decodes it. Leave it off for TV speakers: StreamMe then decodes the sound itself.", on = false),
        Feature("evenSound", "player", "Even sound between channels", "Evens out quiet and loud channels and films. Not while Dolby/DTS passthrough is on, because then the TV gets the sound untouched.", on = false),
        Feature("nightSound", "player", "Night mode for sound", "Softens loud bangs and lifts quiet voices, for late evenings.", on = false, needs = "evenSound"),
        Feature("bgAudio", "player", "Sound with the screen off", "Keeps the sound playing when the screen turns off or you switch apps, with play and pause on the lock screen and from Bluetooth headphones.", on = false),
        Feature("guide", "live", "TV guide and programme info", "The TV Guide page and what’s on now and next on your channels. Turn it off if your provider’s guide is slow or wrong."),
        Feature("startOver", "live", "Start over and replay", "Watch a programme from its start, or one that was on earlier, on channels your provider records.", needs = "guide"),
        Feature("reminders", "live", "Programme reminders", "A notification a minute before a programme you picked starts.", beta = true, needs = "guide"),
        Feature("remSwitch", "live", "Switch to the programme when it starts", "When a programme you set a reminder for starts, StreamMe counts down 10 seconds and switches to it. If you’re watching a film or an episode, it asks first.", beta = true, needs = "reminders"),
        Feature("record", "live", "Recordings", "Record a programme from the guide on this device, or on a USB drive when one is plugged in. On a channel your provider records, it’s copied from catch-up once it has ended; on any other channel it’s saved while it’s on. Your account’s stream limit counts.", beta = true, needs = "guide"),
        Feature("xmltv", "live", "Your own guide (XMLTV)", "A guide address of your own, used as a backup for channels where your provider has no guide. StreamMe doesn’t provide a guide: you add the address. Turning it on opens the setup.", beta = true, on = false, needs = "guide"),
        Feature("prov2", "live", "A second provider", "Another subscription you have: its channels and films become extra versions of yours, to fall back on when one doesn’t play. What only it has isn’t added. Turning it on opens the setup.", beta = true, on = false),
        Feature("chanMerge", "live", "Channel versions as one", "When a channel comes in several versions (HD, HEVC, SD…), it shows as one row and plays the best one."),
        Feature("countries", "live", "Channel countries", "Only channels from the countries you chose are shown."),
        Feature("chanLists", "live", "Your channel lists", "Lists of your own, like Sport or News, next to Favorites."),
        Feature("numKeys", "live", "Jump by channel number", "Type a channel number with the remote to go straight to it.", only = "tv"),
        Feature("merge", "films", "One card per title", "A film or series shows once, even when your provider has it in several languages or qualities. You pick the version when you play."),
        Feature("genreFilter", "films", "Advanced filters", "In Filters: genres (pick several, or rule one out), released from any year to any year, length, and an actor or director. They use each title’s own details, not the names of its categories. Series have them in your provider’s list. For films StreamMe downloads a list of well-known films (made from Wikidata, about 17 MB, once a month) and looks up the others at your provider.", beta = true),
        Feature("ask", "films", "Ask StreamMe", "Say or type what you’d like to watch — “a funny film from the 90s”, “films like Alien”, “with Tom Cruise”, “thrillers between 1985 and 1995”, “about sharks” — and refine it as you go. It looks in your own library, on this device; nothing is sent anywhere.", beta = true),
        Feature("nightLookup", "films", "Look up films while you sleep", "While StreamMe is closed and the device charges, it goes on looking up the details of the films it doesn’t know yet at your provider, about one a second. A TV box that turns its internet off in sleep mode can’t do this."),
        Feature("moreLike", "films", "More like this and collections", "Similar titles, the rest of a film series, and more with the same people, on the details page."),
        Feature("badges", "films", "Badges on posters", "Watched, New episodes, 4K and the file type on posters."),
        Feature("newEps", "films", "New-episode alerts", "A notification when a series in My List or Continue watching gets new episodes.", beta = true),
        Feature("hero", "home", "Featured banner", "Large pictures of films and series at the top of Home."),
        Feature("focusBg", "home", "Follow what you’re on", "On Home, the background changes to the title you move to.", only = "tv"),
        Feature("surprise", "home", "Surprise me", "Picks a film or series for you at random."),
        Feature("voice", "home", "Voice search", "Search by speaking, with the microphone in the search field."),
        Feature("guideSearch", "home", "TV programmes in search", "Search also looks through the TV guide of your channels.", needs = "guide"),
        Feature("downloads", "data", "Downloads", "Save films and episodes on this device to watch without a connection.", only = "touch"),
        Feature("dataSaver", "data", "Mobile data saver", "On mobile data: Full HD before 4K, a question before a 4K film, and smaller pictures."),
        Feature("kids", "profiles", "Choose what kids profiles show", "You pick the categories a kids profile shows (children’s categories are ticked to start with), and opening settings or profiles in it needs your PIN. Off: StreamMe picks the children’s categories by itself.", beta = true),
        Feature("themes", "app", "Themes", "Dark, True black (for OLED screens) or Light, with one of 8 colours. Each profile keeps its own."),
        Feature("updates", "app", "Check for updates by itself", "Looks for a new version of StreamMe when you open the app."),
        Feature("tips", "app", "Tips the first time", "A short hint the first time you open a page."),
        Feature("tvSetup", "app", "Set up a TV from a phone", "The TV shows a code; your phone sends it your sign-in, and from the StreamMe app also your profiles, My List and settings. Only over your home network."),
        Feature("offline", "app", "Offline notice", "Says when the network is gone, and points you to your downloads.", beta = true),
        Feature("shortcuts", "app", "App shortcuts", "Hold the StreamMe icon for Search, Live TV, TV Guide and your last channel.", only = "touch"),
        Feature("widget", "app", "Home-screen widget", "Continue watching and your favourite channels on the phone’s home screen. Add it from the home screen’s list of widgets.", beta = true, only = "touch"),
        Feature("bootStart", "app", "Start with the TV box", "Opens StreamMe when the TV box starts. Not every box allows it; StreamMe tells you if yours doesn’t.", beta = true, on = false, only = "tv"),
        Feature("dim", "app", "Dim the screen on menus", "After a few minutes without the remote on the menus (never while you’re watching), the screen dims, to protect it from burn-in. Any button wakes it.", beta = true, only = "tv"),
    )
}
