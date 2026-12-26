package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The names files are read the way the app reads them. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsForeignNamesBundledTest {
    @Test fun theNamesFilesAreInTheApp() {
        assertTrue((SportsForeignNames.bundled("he.tsv")?.size ?: 0) > 10_000)
    }
}
