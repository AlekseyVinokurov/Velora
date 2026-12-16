package soundgram.music;

import android.content.Context;
import android.content.SharedPreferences;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import soundgram.music.wave.SeedSelector;
import soundgram.music.wave.WaveQueueManager;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

public final class WavePersistenceTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static String key(String name, long uid) { return name + "_user_" + uid; }
    private static WaveQueueManager manager(String genre) throws Exception { return WaveSessionTest.manager(genre); }
    private static void eqValues() {
        check(!SoundGramAudioFX.isEqualizerEnabled(), "disabled EQ restored before playback");
        check(SoundGramAudioFX.getCurrentEqPreset() == 4, "EQ preset restored before creating an audio session");
        check(SoundGramAudioFX.getBandLevel((short) 0) == 325, "custom band restored");
        check(SoundGramAudioFX.getReverbPreset() == 3 && SoundGramAudioFX.getBassLevel() == 400, "reverb/bass values restored");
        check(SoundGramAudioFX.getVirtualizerLevel() == 500 && SoundGramAudioFX.getLoudnessGain() == 175, "remaining effects restored");
        check(SoundGramAudioFX.getCurrentSpeed() == .85f && SoundGramAudioFX.getCurrentPitch() == .9f, "speed and pitch restored before playback");
        check(android.media.audiofx.Equalizer.instances == 0 && MediaController.getInstance().params == 0, "reading preferences does not initialize DSP or change playback parameters");
    }
    public static void main(String[] args) throws Exception {
        try { run(args[0]); }
        finally { SeedSelector.release.countDown(); SmartRadioEngine.stopWaveSession(); }
        System.out.println("PASS: D04 " + args[0] + ": " + checks + " assertions");
    }
    private static void run(String mode) throws Exception {
        SharedPreferences a = MessagesController.getMainSettings(0);
        MediaController media = MediaController.getInstance();
        if (mode.equals("write")) {
            a.edit().putString("wave_genre", "рок").putString("wave_mood", "legacy mood")
                    .putFloat("wave_mood_progress", .2f).putString("unrelated", "keep").commit();
            SmartRadioEngine.restoreSettings(0);
            check(SmartRadioEngine.currentConfig.query.equals("рок") && SmartRadioEngine.currentConfig.moodProgress == .2f, "existing preferences migrate without changing selection");
            check(a.getString("wave_genre", "").equals("рок") && a.getString("unrelated", "").equals("keep"), "legacy keys and unrelated data preserved");
            SmartRadioEngine.restoreSettings(1);
            SmartRadioEngine.currentConfig.mood = "other account";
            check(!SmartRadioEngine.saveSettings(0), "global settings belonging to another account cannot be saved into A");
            SmartRadioEngine.restoreSettings(0);
            check(SmartRadioEngine.currentConfig.query.equals("рок"), "another screen's defaults cannot overwrite confirmed genre");
            SmartRadioEngine.currentConfig.query = "unconfirmed global value";
            SmartRadioEngine.saveSettings(0);
            check(SmartRadioEngine.confirmedGenre(0).equals("рок"), "mood save cannot confirm a genre draft");
            WaveUi ui = new WaveUi();
            ui.selectWaveGenre("draft"); ui.cancelWaveGenreDraft(); ui.restoreWaveSettings();
            check(ui.selectedWaveGenre().equals("рок") && !SmartRadioEngine.hasPendingGenre(0), "Cancel and reopen restore only the confirmed preference");
            ui.waveMoodSlider = new WaveUi.TextView(); ui.waveMoodCaption = new WaveUi.TextView();
            ui.restoreWaveSettings();
            check(ui.waveMoodSlider.progress == 20, "reused screen restores its mood control without saving a programmatic change");
            check(SmartRadioEngine.confirmedMode(0) == soundgram.music.wave.WaveRecommendationMode.MY_WAVE, "existing D04 preferences migrate to My Wave");
            SmartRadioEngine.prepareWave(0, "рок", soundgram.music.wave.WaveRecommendationMode.DISCOVERY, null, null, false);
            a.deferApplyWrites = true;
            SeedSelector.failure = "persisted despite failure";
            ui.applyWaveGenre(new Context(), "persisted despite failure");
            WaveSessionTest.drainUntil(() -> !SmartRadioEngine.hasPendingGenre(0));
            check(SmartRadioEngine.confirmedGenre(0).equals("persisted despite failure"), "queue failure does not roll back Apply");
            check(media.playing == null && !SmartRadioEngine.isWaveActive, "confirmation and failed preparation do not autoplay");
            check(SmartRadioEngine.hasPreparationError(0) && !SmartRadioEngine.hasPreparationError(1), "preparation failure remains visible to a reopened screen for its account only");
            check(a.getString(key("wave_genre", 100), "").equals("persisted despite failure"), "Apply writes through the existing account preferences");
            SmartRadioEngine.prepareGenre(1, "account B", null, null);
            check(SmartRadioEngine.confirmedGenre(0).equals("persisted despite failure"), "other account confirmation is isolated");
            SharedPreferences fx = ApplicationLoader.applicationContext.getSharedPreferences("soundgram_fx", 0);
            fx.edit().putBoolean("eq_enabled", false).putInt("eq_preset", 4).putInt("band_0", 325)
                    .putInt("reverb", 3).putInt("bass", 400).putInt("virtualizer", 500).putInt("loudness", 175)
                    .putFloat("speed", .85f).putFloat("pitch", .9f).commit();
            eqValues();
            return;
        }
        SmartRadioEngine.restoreSettings(0);
        check(SmartRadioEngine.currentConfig.query.equals((mode.equals("verify-latest") || mode.equals("verify-reset")) ? "latest" : "persisted despite failure"), "separate JVM restores confirmed genre from disk");
        check(!SmartRadioEngine.isWaveActive && !SmartRadioEngine.hasPendingGenre(0) && media.playing == null, "restart restoration does not recreate playback or preparation");
        check(SmartRadioEngine.confirmedGenre(1).equals("account B"), "account B survives process restart");
        check(a.getString("unrelated", "").equals("keep"), "update/migration preserves unrelated preferences");
        check(SmartRadioEngine.confirmedMode(0) == soundgram.music.wave.WaveRecommendationMode.DISCOVERY
                && SmartRadioEngine.confirmedMode(1) == soundgram.music.wave.WaveRecommendationMode.MY_WAVE, "mode survives process restart and remains account scoped");
        if (mode.equals("verify-reset")) {
            check(SoundGramAudioFX.getCurrentEqPreset() == 0 && SoundGramAudioFX.getBandLevel((short) 0) == 0, "cold reset persists flat preset and bands across process restart");
            check(SoundGramAudioFX.getCurrentSpeed() == 1f && SoundGramAudioFX.getCurrentPitch() == 1f
                    && SoundGramAudioFX.getBassLevel() == 0 && SoundGramAudioFX.getReverbPreset() == 0,
                    "cold reset persists effect defaults");
            check(android.media.audiofx.Equalizer.instances == 0, "cold reset restoration does not initialize native effects");
            return;
        }
        eqValues();
        if (mode.equals("restore")) {
            UserConfig.users.put(0, 999L); SmartRadioEngine.restoreSettings(0);
            check(SmartRadioEngine.currentConfig.query.equals("инди"), "reused account slot cannot inherit another user's genre");
            check(SmartRadioEngine.confirmedMode(0) == soundgram.music.wave.WaveRecommendationMode.MY_WAVE, "slot reuse cannot inherit the previous user's mode");
            SmartRadioEngine.prepareGenre(0, "new user", null, null);
            UserConfig.users.remove(0); SmartRadioEngine.restoreSettings(0);
            check(SmartRadioEngine.currentConfig.query.equals("persisted despite failure"), "original user's values remain available");
            return;
        }
        if (mode.equals("verify-latest")) {
            SoundGramAudioFX.resetFX();
            check(SoundGramAudioFX.getBandLevel((short) 0) == 0 && SoundGramAudioFX.getCurrentEqPreset() == 0,
                    "reset before playback clears saved custom bands and preset");
            check(android.media.audiofx.Equalizer.instances == 0, "reset does not create an audio session");
            return;
        }
        WaveUi ui = new WaveUi();
        SmartRadioEngine.generateWaveFromSettings(0, ui.genreWaveCallback(new Context()));
        WaveQueueManager active = manager("persisted despite failure");
        active.cb.onTracksFound(WaveSessionTest.tracks("old track")); AndroidUtilities.drain();
        media.position = 64000;
        long session = SmartRadioEngine.getSessionId(0);
        a.failCommits = true;
        ui.selectWaveGenre("write failed"); int errors = WaveUi.Toast.errors;
        ui.applyWaveGenre(new Context(), "write failed");
        check(WaveUi.Toast.errors == errors + 1 && ui.waveDraftGenre.equals("write failed"), "failed durable write remains a draft with visible feedback");
        check(SmartRadioEngine.confirmedGenre(0).equals("persisted despite failure") && !SmartRadioEngine.hasPendingGenre(0), "failed write cannot start preparation or change the preference");
        check(SmartRadioEngine.getSessionId(0) == session && !active.stopped && media.position == 64000, "failed write preserves the active track and session");
        check(!SmartRadioEngine.prepareWave(0, "mode write failed", soundgram.music.wave.WaveRecommendationMode.VARIETY,
                null, null, false) && SmartRadioEngine.confirmedMode(0) == soundgram.music.wave.WaveRecommendationMode.DISCOVERY,
                "failed transaction cannot partially confirm a mode");
        a.failCommits = false;
        ui.applyWaveGenre(new Context(), "older"); WaveQueueManager older = manager("older");
        ui.applyWaveGenre(new Context(), "latest"); WaveQueueManager latest = manager("latest");
        ui.restoreWaveSettings(); ui.selectWaveGenre("cancelled draft"); ui.cancelWaveGenreDraft();
        check(ui.selectedWaveGenre().equals("latest") && SmartRadioEngine.hasPendingGenre(0), "reopen and Cancel keep confirmed genre and same-account preparation");
        older.cb.onTracksFound(WaveSessionTest.tracks("obsolete")); older.cb.onError(); AndroidUtilities.drain();
        check(SmartRadioEngine.confirmedGenre(0).equals("latest") && !active.stopped, "stale success and failure cannot replace confirmed preferences");
        SmartRadioEngine.restoreSettings(1); SmartRadioEngine.restoreSettings(0); ui.restoreWaveSettings();
        latest.cb.onTracksFound(WaveSessionTest.tracks("stale after account switch")); AndroidUtilities.drain();
        check(SmartRadioEngine.getSessionId(0) == session && media.position == 64000 && media.playing.title.equals("old track"), "account/screen restoration preserves active playback and position");
        check(SmartRadioEngine.sCurrentTarget.equals("persisted despite failure") && ui.selectedWaveGenre().equals("latest"), "playing session genre is separate from confirmed UI preference");
        check(ui.waveLiveText.text.equals(ui.getString(WaveUi.R.string.sg_wave_genre_ready))
                && ui.playWaveBtn.imageResource == WaveUi.R.drawable.ic_play, "restored preference shows an explicit start action while the old session keeps playing");
    }
}
