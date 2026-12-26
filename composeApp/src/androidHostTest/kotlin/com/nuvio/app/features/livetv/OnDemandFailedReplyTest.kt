package com.nuvio.app.features.livetv

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.ondemand.OnDemandRepository
import com.nuvio.app.features.livetv.ondemand.OnDemandStore
import com.nuvio.app.features.livetv.ondemand.VodItem
import com.nuvio.app.features.livetv.ondemand.VodKind
import com.nuvio.vpn.android.useDirectNetworkForTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.net.InetAddress
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.test.*

/** A failed or empty On Demand reply must leave the saved catalog and its categories alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class OnDemandFailedReplyTest {
    @get:Rule val temporary = TemporaryFolder()
    private val server = MockWebServer()
    private var categories = MockResponse().setResponseCode(500)
    private var titles = MockResponse().setBody("""[{"stream_id":1,"name":"One","category_id":"5"}]""")
    private val byCategory = HashMap<String, MockResponse>()
    private var previous: SQLiteOpenHelper? = null
    private val helperField get() = OnDemandStore.javaClass.getDeclaredField("helper").apply { isAccessible = true }

    @Before fun setup() {
        useDirectNetworkForTest(RuntimeEnvironment.getApplication())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if ("get_vod_categories" in request.path.orEmpty()) categories
                else byCategory[request.requestUrl?.queryParameter("category_id")] ?: titles
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val databases = temporary.newFolder("databases")
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String): File = File(databases, name)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
                openOrCreateDatabase(name, mode, factory, null)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).absolutePath, factory, SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler)
        }
        previous = helperField.get(OnDemandStore) as? SQLiteOpenHelper
        val constructor = OnDemandStore.javaClass.declaredClasses.single { it.simpleName == "Helper" }
            .getDeclaredConstructor(Context::class.java).apply { isAccessible = true }
        helperField.set(OnDemandStore, constructor.newInstance(context))
        OnDemandStore.replace("p", VodKind.MOVIE, listOf("5" to "Films"),
            sequenceOf(VodItem("p", VodKind.MOVIE, "1", "One", null, "5", "mp4", null, 2020, null, 1L)))
    }

    @After fun cleanup() {
        (helperField.get(OnDemandStore) as? SQLiteOpenHelper)?.close()
        helperField.set(OnDemandStore, previous)
        server.shutdown()
    }

    private fun import(): Any? = runBlocking(Dispatchers.IO) {
        val method = OnDemandRepository::class.java
            .getDeclaredMethod("importXtream", PlaylistSource::class.java, VodKind::class.java, kotlin.coroutines.Continuation::class.java)
            .apply { isAccessible = true }
        val playlist = PlaylistSource("p", "Provider", "", providerKind = "xtream",
            xtreamServer = "http://127.0.0.1:${server.port}", xtreamUsername = "user", xtreamPassword = "pass")
        suspendCoroutineUninterceptedOrReturn<Any?> { continuation ->
            try {
                method.invoke(OnDemandRepository, playlist, VodKind.MOVIE, continuation)
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        }
    }

    @Test fun aFailedCategoryRequestKeepsTheSavedCategories() {
        import()
        assertEquals(mapOf("5" to "Films"), OnDemandStore.categoryNames("p", VodKind.MOVIE))
    }

    @Test fun aCutOffListIsAskedForOneCategoryAtATime() {
        categories = MockResponse().setBody("""[{"category_id":"5","category_name":"Films"},{"category_id":"6","category_name":"More"}]""")
        titles = MockResponse().setBody("""[{"stream_id":2,"name":"Two","category_id":"5"},{"stream_id":3,"na""")
        byCategory["5"] = MockResponse().setBody("""[{"stream_id":2,"name":"Two","category_id":"5"}]""")
        byCategory["6"] = MockResponse().setBody("""[{"stream_id":3,"name":"Three","category_id":"6"}]""")
        import()
        // Both categories answered, so the title the provider dropped goes.
        assertEquals(2, OnDemandStore.count(VodKind.MOVIE))
    }

    @Test fun aCategoryThatDoesNotAnswerKeepsItsSavedTitles() {
        categories = MockResponse().setBody("""[{"category_id":"5","category_name":"Films"},{"category_id":"6","category_name":"More"}]""")
        titles = MockResponse().setBody("""[{"stream_id":2,"name":"Two","category_id":"6"},{"stream_id":3,"na""")
        byCategory["5"] = MockResponse().setResponseCode(500)
        byCategory["6"] = MockResponse().setBody("""[{"stream_id":2,"name":"Two","category_id":"6"}]""")
        import()
        assertEquals(2, OnDemandStore.count(VodKind.MOVIE))
    }

    @Test fun anEmptyOrJunkTitleListKeepsTheSavedTitles() {
        categories = MockResponse().setBody("""[{"category_id":"5","category_name":"Films"}]""")
        for (reply in listOf("[]", """{"error":"busy"}""")) {
            titles = MockResponse().setBody(reply)
            assertFails { import() }
            assertEquals(1, OnDemandStore.count(VodKind.MOVIE))
        }
    }
}
