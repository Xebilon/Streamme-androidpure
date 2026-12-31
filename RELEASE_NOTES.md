StreamMe **1.1** is quicker, uses less of your provider, and fixes what a full test of 1.0 found. It installs over 1.0, and everything you have stays.

### Faster
- **Signing in, updating and searching** with a big library take much less time: two to six times less in our tests.
- **The first film VLC plays** (AVI, WMV, FLV) starts in a few seconds on newer Android versions. It could take over a minute.
- **Updates in the background** are gentler, and a TV box with 1 GB of memory and a very big library no longer closes StreamMe in the middle of one.

### Fixed
- StreamMe could close when a provider lists the same channel twice, when a playlist's addresses all end the same, or when the guide has two programmes at the same time.
- StreamMe could close when you opened the player's channel list after choosing a channel from another list.
- **Recordings** go on after a restart, also on Android 15, and stop in good order when the storage is full. Recording a channel from your second provider works.
- **A list your provider didn't send** no longer looks empty: StreamMe says so, and gets it by itself a little later.
- When your provider is down, StreamMe waits longer between tries.
- **Reminders** are kept after the device restarts, and come on time.
- **A channel that freezes** connects again within seconds, also when it has only one version. Going on from a pause keeps your place after a short drop.
- **Multi-view** tries a channel's other versions when one is dead.
- **On a TV**, Home starts at the very top, with the featured title in full.

### Safer
- **Signing out** removes your password from everywhere in the app, and stops the checks for new episodes.
- Your sign-in is left out of Google's backup in the cloud, and a second provider's password is left out of the backup file.
- A link on a web page can't have your sign-in sent to somewhere outside your home network.
- **The PIN** has a wait after five wrong tries.
- Releases are signed with a new, secret key, so nobody else can make an update that Android takes for StreamMe (Android 9 and newer).

### Good to know
- The first start after this update reads your library from the provider once more, like the first sign-in. After that it opens straight away again.
- With VLC, subtitles in Chinese, Japanese or Korean need that language to be the device's language or your subtitle language in StreamMe.
