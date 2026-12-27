# Velora music UI

Paths are relative to `TMessagesProj/src/main/java/`.

| Surface | File | Entry points |
| --- | --- | --- |
| Home and Wave | `soundgram/music/ChannelMusicFragment.java`, `soundgram/music/MusicHomeView.java` | `createWavePage`, `updateHeroMotion`, `ShelfHolder`, `openHomeItem` |
| Wave settings | `soundgram/music/AuroraWaveFragment.java`, `soundgram/ui/AuroraMotionView.java`, `soundgram/ui/AuroraWaveView.java` | `applySelection`, `togglePlayback`, `updateMotion`, `onDraw` |
| Search and library | `soundgram/music/ChannelMusicFragment.java` | `openSearch`, `closeSearch`, `onSearchInputChanged`, `refreshFilteredLibrary`, `LibraryCards` |
| Profiles and navigation | `soundgram/music/ChannelMusicFragment.java`, `soundgram/ui/RadioSectionStripView.java` | `ArtistProfileFragment`, `AlbumProfileFragment`, `setSelectedTab` |
| Mini-player and artwork | `soundgram/music/ChannelMusicFragment.java`, `soundgram/ui/MiniPlayerGesture.java` | `MiniPlayerView`, `setAudioCover`, `loadEmbeddedCover` |
| Player and queue | `org/telegram/ui/Components/AudioPlayerAlert.java`, `soundgram/music/MusicFavorites.java` | `musicSurface`, `installPlayerDrag`, `playerTabs`, `QueueAdapter`, `toggle` |
| Lyrics | `soundgram/music/lyrics/AuroraLyricsSheet.java` | `playbackChanged`, `highlight`, `seek`, `closeLyrics` |
| Appearance | `soundgram/ui/` | `MusicAppearanceView.java`, `MusicAppearance.java`, `MusicPalette.java`, `SoundGramDesignTokens.java` |

Keep navigation independent of playback. Queue clicks resolve the original object against the live MediaController playlist. Search history lives in the fragment. Favorites use account-scoped metadata.

Strings live in `TMessagesProj/src/main/res/values{,-ru,-ru-rRU}/strings_soundgram.xml`. Host checks live in `tests/music/{home,aurora,appearance,player,lyrics}_run.py`.
