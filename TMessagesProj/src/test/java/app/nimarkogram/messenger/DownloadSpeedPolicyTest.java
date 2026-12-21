package app.nimarkogram.messenger;

public final class DownloadSpeedPolicyTest {

    public static void main(String[] args) {
        assertProfile(DownloadSpeedPolicy.BOOST_NONE, false, 128 * 1024, 4);
        assertProfile(DownloadSpeedPolicy.BOOST_NONE, true, 512 * 1024, 8);
        assertProfile(DownloadSpeedPolicy.BOOST_AVERAGE, false, 512 * 1024, 8);
        assertProfile(DownloadSpeedPolicy.BOOST_AVERAGE, true, 512 * 1024, 8);
        assertProfile(DownloadSpeedPolicy.BOOST_EXTREME, false, 1024 * 1024, 12);
        assertProfile(DownloadSpeedPolicy.BOOST_EXTREME, true, 1024 * 1024, 12);
        assertProfile(-1, false, 128 * 1024, 4);
        assertProfile(-1, true, 512 * 1024, 8);
        assertProfile(99, false, 128 * 1024, 4);
        assertProfile(99, true, 512 * 1024, 8);

        require(DownloadSpeedPolicy.normalizeBoost(-1) == DownloadSpeedPolicy.BOOST_NONE,
                "negative persisted value must be disabled");
        require(DownloadSpeedPolicy.normalizeBoost(99) == DownloadSpeedPolicy.BOOST_NONE,
                "unknown persisted value must be disabled");
    }

    private static void assertProfile(int boost, boolean telegramLarge,
                                      int expectedChunk, int expectedRequests) {
        DownloadSpeedPolicy.Profile profile =
                DownloadSpeedPolicy.resolve(boost, telegramLarge);
        require(profile.chunkSize == expectedChunk,
                "unexpected chunk: " + profile.chunkSize + " expected " + expectedChunk);
        require(profile.maxRequests == expectedRequests,
                "unexpected request count: " + profile.maxRequests + " expected " + expectedRequests);
        require(profile.chunkSize <= 1024 * 1024,
                "Telegram limit must stay at or below 1 MiB");
        require(profile.inFlightBytes() == (long) expectedChunk * expectedRequests,
                "unexpected in-flight byte budget");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private DownloadSpeedPolicyTest() {
    }
}
