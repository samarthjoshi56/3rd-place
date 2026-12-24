package com.roamly.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationListener
import android.os.Looper
import android.net.Uri
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.roamly.app.data.OfflineStore
import com.roamly.app.data.PlaceDto
import com.roamly.app.data.MediaLinkValidator
import com.roamly.app.data.RoamlyApi
import com.roamly.app.sync.SyncWorker
import com.roamly.app.sync.RealtimeClient
import com.roamly.app.notifications.RoamlyNotifications
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import java.util.concurrent.TimeUnit

private val Forest = Color(0xFF315C49)
private val Paper = Color(0xFFF5F4EE)
private val Ink = Color(0xFF202823)
private val Muted = Color(0xFF77817A)
private val OSM_STYLE = """{"version":8,"sources":{"osm":{"type":"raster","tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],"tileSize":256,"attribution":"© OpenStreetMap contributors"}},"layers":[{"id":"osm","type":"raster","source":"osm"}]}"""

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val sync = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("roamly-offline-sync", ExistingPeriodicWorkPolicy.KEEP, sync)
        scheduleImmediateSync(this)
        setContent { RoamlyApp() }
    }
}

@Composable
private fun RoamlyApp() {
    val context = LocalContext.current
    val api = remember { RoamlyApi(context) }
    val offline = remember { OfflineStore(context) }
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf(api.session) }
    var tab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var places by remember { mutableStateOf(emptyList<PlaceDto>()) }
    var results by remember { mutableStateOf(emptyList<PlaceDto>()) }
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<PlaceDto?>(null) }
    var feed by remember { mutableStateOf(JSONArray()) }
    var friends by remember { mutableStateOf(JSONArray()) }
    var collections by remember { mutableStateOf(JSONArray()) }
    var detailReviews by remember { mutableStateOf(JSONArray()) }
    var detailMedia by remember { mutableStateOf(JSONArray()) }
    var detailPhotoUrls by remember { mutableStateOf(emptyList<String>()) }
    var profile by remember { mutableStateOf(JSONObject()) }
    var showAdd by remember { mutableStateOf(false) }
    var showCollection by remember { mutableStateOf(false) }
    var showPeople by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Cafe") }
    var description by remember { mutableStateOf("") }
    var visibility by remember { mutableStateOf("private") }
    var contentVisibility by remember { mutableStateOf("private") }
    var personQuery by remember { mutableStateOf("") }
    var people by remember { mutableStateOf(JSONArray()) }
    var collectionName by remember { mutableStateOf("") }
    var collectionDescription by remember { mutableStateOf("") }
    var authEmail by remember { mutableStateOf("") }
    var authPassword by remember { mutableStateOf("") }
    var authName by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    var mapObject by remember { mutableStateOf<MapLibreMap?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notice = if (granted) "Notifications enabled." else "Notifications remain disabled."
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) {
            scope.launch {
                val location = currentLocation(context)
                if (location != null) mapObject?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(location.latitude, location.longitude), 14.0))
                else notice = "No recent GPS fix. Move outdoors and try again."
            }
        } else notice = "Location permission was not granted."
    }

    fun reload() {
        if (api.session == null) { session = null; return }
        scope.launch {
            busy = true
            try {
                val data = withContext(Dispatchers.IO) {
                    Triple(api.loadPlaces(), api.profile(), api.friends())
                }
                places = data.first
                profile = data.second
                visibility = data.second.optString("visibility", "private")
                friends = data.third
                feed = withContext(Dispatchers.IO) { api.feed() }
                collections = withContext(Dispatchers.IO) { api.collections() }
                places.forEach { p -> offline.cachePlace(api.session!!.userId, p.id, placeJson(p)) }
                session = api.session
                error = ""
            } catch (e: Exception) {
                error = e.message ?: "Could not load Roamly data."
                if (places.isEmpty()) {
                    places = offline.cachedPlaces(api.session?.userId.orEmpty()).mapNotNull { json ->
                        runCatching { jsonPlace(json) }.getOrNull()
                    }
                    notice = "Showing saved offline data. Changes will sync when the network returns."
                }
            } finally { busy = false }
        }
    }

    fun task(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            error = ""
            notice = ""
            try { action(); reload() }
            catch (e: Exception) { error = e.message ?: "Something went wrong." }
            finally { busy = false }
        }
    }

    LaunchedEffect(session?.userId) { if (session != null) reload() }
    LaunchedEffect(selected?.id) {
        val id = selected?.id
        if (id.isNullOrBlank() || id.startsWith("photon:")) {
            detailReviews = JSONArray()
            detailMedia = JSONArray()
            detailPhotoUrls = emptyList()
        } else {
            runCatching {
                val loaded = withContext(Dispatchers.IO) {
                    Triple(api.reviews(id), api.media(id), api.photos(id))
                }
                detailReviews = loaded.first
                detailMedia = loaded.second
                detailPhotoUrls = withContext(Dispatchers.IO) {
                    (0 until loaded.third.length()).mapNotNull { i ->
                        val path = loaded.third.optJSONObject(i)?.optString("storage_path")
                        if (path.isNullOrBlank()) null else runCatching { api.signedUrl(path) }.getOrNull()
                    }
                }
            }
        }
    }
    DisposableEffect(session?.userId) {
        val realtime = if (session != null) RealtimeClient(api) { table ->
            scope.launch {
                if (table == "friendships") RoamlyNotifications.show(context, "Roamly", "Your friend circle has an update.")
                if (table == "activity_events") RoamlyNotifications.show(context, "Roamly", "New activity from your circle.")
                runCatching {
                    feed = withContext(Dispatchers.IO) { api.feed() }
                    friends = withContext(Dispatchers.IO) { api.friends() }
                }
            }
        } else null
        realtime?.connect()
        onDispose { realtime?.close() }
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = Forest, onPrimary = Color.White, background = Paper, surface = Color.White, onSurface = Ink)) {
        if (session == null) {
            AuthScreen(
                register, { register = it }, authName, { authName = it }, authEmail, { authEmail = it },
                authPassword, { authPassword = it }, busy, error, notice,
                onSubmit = {
                    task {
                        val result = withContext(Dispatchers.IO) {
                            if (register) api.signUp(authEmail.trim(), authPassword, authName.trim())
                            else api.signIn(authEmail.trim(), authPassword)
                        }
                        if (result == null) notice = "Account created. Check your email to confirm it, then sign in."
                        else { session = result; scheduleImmediateSync(context); notice = "Signed in." }
                    }
                },
                onForgotPassword = {
                    task { withContext(Dispatchers.IO) { api.sendPasswordReset(authEmail.trim()) }; notice = "Password reset email sent." }
                }
            )
        } else {
            val tabs = listOf("Explore", "Saved", "Friends", "Journal", "Collections", "Profile")
            val icons = listOf(Icons.Default.Explore, Icons.Default.Bookmark, Icons.Default.People, Icons.Default.MenuBook, Icons.Default.CollectionsBookmark, Icons.Default.Person)
            Scaffold(
                containerColor = Paper,
                topBar = {
                    Row(Modifier.fillMaxWidth().background(Paper).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("ROAMLY", color = Forest, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                            Text(tabs[tab], color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        }
                        if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        IconButton(onClick = { reload() }) { Icon(Icons.Default.Refresh, "Refresh") }
                    }
                },
                bottomBar = {
                    NavigationBar(containerColor = Color.White) {
                        tabs.forEachIndexed { i, label ->
                            NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(icons[i], label) }, label = { Text(label, fontSize = 9.sp) })
                        }
                    }
                },
                floatingActionButton = {
                    if (tab == 0 || tab == 3 || tab == 4) FloatingActionButton(onClick = {
                        when (tab) { 4 -> showCollection = true; else -> showAdd = true }
                    }, containerColor = Forest, contentColor = Color.White) { Icon(Icons.Default.Add, "Add") }
                }
            ) { padding ->
                Column(Modifier.padding(padding).fillMaxSize()) {
                    if (error.isNotBlank()) MessageStrip(error, true) { error = "" }
                    if (notice.isNotBlank()) MessageStrip(notice, false) { notice = "" }
                    when (tab) {
                        0 -> ExploreScreen(
                            search, { search = it }, places, results, mapObject, onMapReady = { mapObject = it }, onLocate = {
                                val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (fine || coarse) { scope.launch { val loc = currentLocation(context); if (loc != null) mapObject?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 14.0)) else notice = "No recent GPS fix available." } }
                                else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            },
                            onSearch = { q ->
                                if (q.isBlank()) { results = emptyList(); return@ExploreScreen }
                                task { results = withContext(Dispatchers.IO) { api.parsePlaces(api.photon(q)) } }
                            },
                            onSave = { p -> task {
                                val id = ensureCloudPlace(api, offline, p)
                                withContext(Dispatchers.IO) {
                                    try { api.savePlace(id) }
                                    catch (_: Exception) { offline.enqueue("saved_places", JSONObject().put("user_id", api.session!!.userId).put("place_id", id)); offline.cachePlace(api.session!!.userId, id, placeJson(p.copy(id = id, saved = true))); notice = "Saved offline. It will sync when you reconnect." }
                                }
                                if (notice.isBlank()) notice = "Saved to your places."
                            } },
                            onVisit = { p -> task {
                                val id = ensureCloudPlace(api, offline, p)
                                withContext(Dispatchers.IO) {
                                    try { api.visitPlace(id, p.description, contentVisibility) }
                                    catch (_: Exception) {
                                        offline.enqueue("visits", JSONObject().put("user_id", api.session!!.userId).put("place_id", id).put("note", p.description).put("visibility", contentVisibility))
                                        offline.enqueue("activity_events", JSONObject().put("actor_id", api.session!!.userId).put("event_type", "visited").put("place_id", id).put("visibility", contentVisibility))
                                        offline.cachePlace(api.session!!.userId, id, placeJson(p.copy(id = id, visited = true)))
                                        notice = "Visit saved offline. It will sync when you reconnect."
                                    }
                                }
                                if (notice.isBlank()) notice = "Added to your journal."
                            } },
                            onDetails = { selected = it },
                            onPeople = { showPeople = true }
                        )
                        1 -> PlaceListScreen("Saved places", places.filter { it.saved }, "Places you save will appear here.", { selected = it })
                        2 -> FriendsScreen(friends, feed, { showPeople = true }, { id -> task { withContext(Dispatchers.IO) { api.respondFriend(id, true) }; notice = "Friend request accepted." } }, { id -> task { withContext(Dispatchers.IO) { api.respondFriend(id, false) } } })
                        3 -> PlaceListScreen("Your journal", places.filter { it.visited }, "Places you visit will appear here.", { selected = it })
                        4 -> CollectionsScreen(collections)
                        else -> ProfileScreen(profile, places.count { it.visited }, places.count { it.saved }, visibility, { v -> visibility = v; task { withContext(Dispatchers.IO) { api.updatePrivacy(v) }; notice = "Privacy updated." } }, { username, bio, displayName -> task { withContext(Dispatchers.IO) { api.updateProfile(username, bio, displayName) }; notice = "Profile updated." } }, { if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else notice = "Notifications are enabled on this Android version." }, { task { withContext(Dispatchers.IO) { api.signOut() }; session = null; tab = 0 } })
                    }
                }
            }
        }

        if (showAdd) AddPlaceDialog(name, { name = it }, address, { address = it }, category, { category = it }, description, { description = it }, contentVisibility, { contentVisibility = it }, onDismiss = { showAdd = false }, onAdd = {
            val dto = PlaceDto("", name.trim(), address.trim(), category.trim(), description.trim(), null, null)
            task {
                withContext(Dispatchers.IO) {
                    try { api.createPlace(dto, contentVisibility) }
                    catch (e: Exception) {
                        val localId = java.util.UUID.randomUUID().toString()
                        offline.enqueue("places", JSONObject().put("id", localId).put("created_by", api.session!!.userId).put("name", dto.name).put("address", dto.address).put("category", dto.category).put("description", dto.description).put("visibility", contentVisibility))
                        offline.cachePlace(api.session!!.userId, localId, placeJson(dto.copy(id = localId)))
                        notice = "Saved offline. It will sync when you reconnect."
                    }
                }
                name = ""; address = ""; description = ""; showAdd = false
            }
        })
        if (showCollection) CollectionDialog(collectionName, { collectionName = it }, collectionDescription, { collectionDescription = it }, contentVisibility, { contentVisibility = it }, { showCollection = false }, {
            task { withContext(Dispatchers.IO) { try { api.createCollection(collectionName.trim(), collectionDescription.trim(), contentVisibility) } catch (_: Exception) { offline.enqueue("collections", JSONObject().put("owner_id", api.session!!.userId).put("name", collectionName.trim()).put("description", collectionDescription.trim()).put("visibility", contentVisibility)); notice = "Collection saved offline. It will sync when you reconnect." } }; collectionName = ""; collectionDescription = ""; showCollection = false }
        })
        if (showPeople) PeopleDialog(personQuery, { personQuery = it; if (it.length >= 2) task { people = withContext(Dispatchers.IO) { api.searchPeople(it) } } }, people, onDismiss = { showPeople = false }, onAdd = { id -> task { withContext(Dispatchers.IO) { api.sendFriend(id) }; notice = "Friend request sent."; showPeople = false } })
        selected?.let { place ->
            PlaceDetailsDialog(
                place, contentVisibility, { contentVisibility = it }, collections, detailReviews, detailMedia, detailPhotoUrls, onDismiss = { selected = null },
                onAddToCollection = { collectionId -> task { val id = ensureCloudPlace(api, offline, place); withContext(Dispatchers.IO) { try { api.addToCollection(collectionId, id) } catch (_: Exception) { offline.enqueue("collection_places", JSONObject().put("collection_id", collectionId).put("place_id", id), api.session!!.userId); notice = "Saved offline. It will sync when you reconnect." } }; if (notice.isBlank()) notice = "Added to collection."; selected = null } },
                onReview = { rating, body -> task { val id = ensureCloudPlace(api, offline, place); withContext(Dispatchers.IO) { try { api.review(id, rating, body, contentVisibility) } catch (_: Exception) { offline.enqueue("reviews", JSONObject().put("user_id", api.session!!.userId).put("place_id", id).put("rating", rating).put("body", body).put("visibility", contentVisibility)); notice = "Review saved offline. It will sync when you reconnect." } }; if (notice.isBlank()) notice = "Review saved."; selected = null } },
                onMedia = { provider, url -> if (!MediaLinkValidator.isAllowed(provider, url)) error = "Enter a valid HTTPS Instagram or YouTube link." else task { val id = ensureCloudPlace(api, offline, place); withContext(Dispatchers.IO) { try { api.addMedia(id, provider, url) } catch (_: Exception) { offline.enqueue("media_links", JSONObject().put("owner_id", api.session!!.userId).put("place_id", id).put("provider", provider).put("url", url)); notice = "Link saved offline. It will sync when you reconnect." } }; if (notice.isBlank()) notice = "Link saved."; selected = null } },
                onPhoto = { uri ->
                    task {
                        withContext(Dispatchers.IO) {
                            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not read photo.")
                            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                            val id = ensureCloudPlace(api, offline, place)
                            api.addPhoto(id, bytes, mime)
                        }
                        notice = "Photo uploaded."
                    }
                }
            )
        }
    }
}

private fun scheduleImmediateSync(context: Context) {
    val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(constraints).build()
    WorkManager.getInstance(context).enqueueUniqueWork("roamly-sync-now", ExistingWorkPolicy.KEEP, request)
}

private suspend fun currentLocation(context: Context): Location? {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!fine && !coarse) return null
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val last = try {
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }.maxByOrNull { it.time }
    } catch (_: SecurityException) { null }
    if (last != null && System.currentTimeMillis() - last.time < 120_000) return last
    return withTimeoutOrNull(12_000) {
        suspendCancellableCoroutine { continuation ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (continuation.isActive) continuation.resume(location)
                    runCatching { manager.removeUpdates(this) }
                }
            }
            try {
                val provider = if (fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
                manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                continuation.invokeOnCancellation { runCatching { manager.removeUpdates(listener) } }
            } catch (_: Exception) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }
}

private fun placeJson(p: PlaceDto) = JSONObject().put("id", p.id).put("name", p.name).put("address", p.address).put("category", p.category).put("description", p.description).put("latitude", p.latitude).put("longitude", p.longitude).put("saved", p.saved).put("visited", p.visited)
private fun jsonPlace(o: JSONObject) = PlaceDto(o.getString("id"), o.getString("name"), o.optString("address"), o.optString("category"), o.optString("description"), if (o.isNull("latitude")) null else o.optDouble("latitude"), if (o.isNull("longitude")) null else o.optDouble("longitude"), null, o.optBoolean("saved"), o.optBoolean("visited"))
private fun ensureCloudPlace(api: RoamlyApi, offline: OfflineStore, p: PlaceDto): String {
    if (p.id.isNotBlank() && !p.id.startsWith("photon:")) return p.id
    return try { api.createPlace(p) } catch (_: Exception) {
        val id = java.util.UUID.randomUUID().toString()
        val userId = api.session?.userId ?: throw IllegalStateException("Sign in required")
        offline.enqueue("places", JSONObject().put("id", id).put("created_by", userId).put("name", p.name).put("address", p.address).put("category", p.category).put("description", p.description).put("visibility", "private"))
        offline.cachePlace(userId, id, placeJson(p.copy(id = id)))
        id
    }
}

@Composable
private fun AuthScreen(register: Boolean, onRegister: (Boolean) -> Unit, name: String, onName: (String) -> Unit, email: String, onEmail: (String) -> Unit, password: String, onPassword: (String) -> Unit, busy: Boolean, error: String, notice: String, onSubmit: () -> Unit, onForgotPassword: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Paper).padding(26.dp), verticalArrangement = Arrangement.Center) {
        Text("ROAMLY", color = Forest, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
        Spacer(Modifier.height(10.dp))
        Text(if (register) "Create your account" else "Your city. Your circle. Your journal.", fontSize = 29.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text("Keep places you love. Share them with people you trust.", color = Muted, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
        if (register) OutlinedTextField(name, onName, Modifier.fillMaxWidth(), label = { Text("Display name") }, singleLine = true)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(email, onEmail, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(password, onPassword, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp))
        if (notice.isNotBlank()) Text(notice, color = Forest, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(18.dp))
        Button(onClick = onSubmit, enabled = !busy && email.contains("@") && password.length >= 6 && (!register || name.isNotBlank()), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp) else Text(if (register) "Create account" else "Sign in")
        }
        if (!register) TextButton(onClick = onForgotPassword, enabled = email.contains("@"), modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Forgot password?") }
        TextButton(onClick = { onRegister(!register) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(if (register) "Already have an account? Sign in" else "New to Roamly? Create account") }
    }
}

@Composable
private fun ExploreScreen(query: String, onQuery: (String) -> Unit, places: List<PlaceDto>, results: List<PlaceDto>, mapObject: MapLibreMap?, onMapReady: (MapLibreMap) -> Unit, onLocate: () -> Unit, onSearch: (String) -> Unit, onSave: (PlaceDto) -> Unit, onVisit: (PlaceDto) -> Unit, onDetails: (PlaceDto) -> Unit, onPeople: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, onQuery, Modifier.weight(1f), placeholder = { Text("Search places and areas") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(15.dp))
            IconButton(onClick = { onSearch(query) }) { Icon(Icons.Default.Search, "Search") }
            IconButton(onClick = onPeople) { Icon(Icons.Default.PersonAdd, "Find friends") }
        }
        Text("MAP · OPENSTREETMAP", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 5.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) { TextButton(onClick = onLocate) { Icon(Icons.Default.MyLocation, null); Spacer(Modifier.width(4.dp)); Text("My location") } }
        OpenMap(Modifier.fillMaxWidth().height(205.dp), onReady = onMapReady)
        LaunchedEffect(mapObject, places, results) {
            mapObject?.let { map ->
                map.clear()
                val mapped = (results.ifEmpty { places }).filter { it.latitude != null && it.longitude != null }
                mapped.forEach { p ->
                    map.addMarker(MarkerOptions().position(LatLng(p.latitude!!, p.longitude!!)).title(p.name).snippet(p.address))
                }
                if (results.isNotEmpty() && mapped.isNotEmpty()) {
                    val first = mapped.first()
                    map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.latitude!!, first.longitude!!), 14.0))
                }
            }
        }
        Text(if (results.isNotEmpty()) "Search results" else "Your places", fontWeight = FontWeight.Bold, fontSize = 19.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        val visible = if (results.isNotEmpty()) results else places
        if (visible.isEmpty()) EmptyState("No places yet", "Search for a place or add one to start your journal.")
        else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(visible, key = { it.id }) { p -> PlaceCard(p, onSave, onVisit, onDetails) }
        }
    }
}

@Composable
private fun OpenMap(modifier: Modifier = Modifier, onReady: (MapLibreMap) -> Unit) {
    val context = LocalContext.current
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            getMapAsync { map ->
                map.setStyle(Style.Builder().fromJson(OSM_STYLE)) {
                    map.cameraPosition = CameraPosition.Builder().target(LatLng(12.9716, 77.5946)).zoom(10.5).build()
                    onReady(map)
                }
            }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(mapView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }
    androidx.compose.ui.viewinterop.AndroidView(factory = { mapView }, modifier = modifier)
}

@Composable
private fun PlaceCard(place: PlaceDto, onSave: (PlaceDto) -> Unit, onVisit: (PlaceDto) -> Unit, onDetails: (PlaceDto) -> Unit) {
    Surface(color = Color.White, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().clickable { onDetails(place) }) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Color(0xFFE6ECE5), shape = RoundedCornerShape(12.dp), modifier = Modifier.size(46.dp)) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Place, null, tint = Forest) } }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(place.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(place.address.ifBlank { "Address not available" }, color = Muted, fontSize = 12.sp)
                    Text(place.category.replaceFirstChar { it.uppercase() }, color = Forest, fontSize = 11.sp)
                }
                if (place.rating != null) Text("★ ${place.rating}", color = Color(0xFF9A6C2F), fontWeight = FontWeight.Bold)
            }
            if (place.description.isNotBlank()) Text(place.description, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 9.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (place.visited) "IN JOURNAL" else "", color = Forest, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { onSave(place) }) { Icon(Icons.Default.BookmarkAdd, null); Spacer(Modifier.width(4.dp)); Text(if (place.saved) "Saved" else "Save") }
                TextButton(onClick = { onVisit(place) }) { Icon(Icons.Default.CheckCircle, null); Spacer(Modifier.width(4.dp)); Text(if (place.visited) "Visited" else "I went") }
            }
        }
    }
}

@Composable
private fun PlaceListScreen(title: String, places: List<PlaceDto>, empty: String, onDetails: (PlaceDto) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 10.dp))
        if (places.isEmpty()) EmptyState("Nothing here yet", empty)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) { items(places, key = { it.id }) { PlaceCard(it, {}, {}, onDetails) } }
    }
}

@Composable
private fun FriendsScreen(friendships: JSONArray, feed: JSONArray, onFind: () -> Unit, onAccept: (String) -> Unit, onDecline: (String) -> Unit) {
    val context = LocalContext.current
    val userId = remember { RoamlyApi(context).session?.userId.orEmpty() }
    val rows = (0 until friendships.length()).mapNotNull { friendships.optJSONObject(it) }
    val incoming = rows.filter { it.optString("addressee_id") == userId && it.optString("status") == "pending" }
    val accepted = rows.filter { it.optString("status") == "accepted" }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Button(onClick = onFind, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text("Find people") }
        Text("Friend requests", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(vertical = 10.dp))
        if (incoming.isEmpty()) Text("No pending requests.", color = Muted)
        incoming.forEach { f ->
            CardRow("Friend request", f.optString("requester_id").take(8), trailing = { Row { TextButton(onClick = { onAccept(f.optString("id")) }) { Text("Accept") }; TextButton(onClick = { onDecline(f.optString("id")) }) { Text("Decline") } } })
        }
        Text("Your circle · ${accepted.size}", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(vertical = 10.dp))
        accepted.forEach { f ->
            val otherId = if (f.optString("requester_id") == userId) f.optString("addressee_id") else f.optString("requester_id")
            val friendName = f.optJSONObject("profiles")?.optString("display_name")?.takeIf { it.isNotBlank() } ?: otherId.take(8)
            Text("Friend · " + friendName, modifier = Modifier.padding(8.dp), color = Ink)
        }
        Text("Friend activity", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(vertical = 10.dp))
        if (feed.length() == 0) Text("Activity from your circle will appear here.", color = Muted)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items((0 until feed.length()).mapNotNull { feed.optJSONObject(it) }) { event ->
                val place = event.optJSONObject("places")?.optString("name") ?: "a place"
                val action = when (event.optString("event_type")) { "visited" -> "visited"; "reviewed" -> "reviewed"; "saved" -> "saved"; "created_place" -> "added"; else -> "updated" }
                CardRow((event.optJSONObject("profiles")?.optString("display_name")?.takeIf { it.isNotBlank() } ?: "A friend") + " " + action + " " + place, event.optString("created_at").take(10))
            }
        }
    }
}

@Composable
private fun CollectionsScreen(collections: JSONArray) {
    val rows = (0 until collections.length()).mapNotNull { collections.optJSONObject(it) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Your collections", fontWeight = FontWeight.Bold, fontSize = 19.sp)
        if (rows.isEmpty()) EmptyState("Create your first collection", "Group places into lists such as date spots, cafes to try, or weekend trips.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) { items(rows) { c -> CardRow(c.optString("name"), c.optString("description").ifBlank { c.optString("visibility") }) } }
    }
}

@Composable
private fun ProfileScreen(profile: JSONObject, visited: Int, saved: Int, visibility: String, onPrivacy: (String) -> Unit, onProfileEdit: (String, String, String) -> Unit, onEnableNotifications: () -> Unit, onSignOut: () -> Unit) {
    var username by remember(profile) { mutableStateOf(profile.optString("username")) }
    var bio by remember(profile) { mutableStateOf(profile.optString("bio")) }
    var displayName by remember(profile) { mutableStateOf(profile.optString("display_name")) }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(color = Color(0xFFE4EAE2), shape = CircleShape, modifier = Modifier.size(64.dp)) { Box(contentAlignment = Alignment.Center) { Text(profile.optString("display_name").firstOrNull()?.uppercase() ?: "R", color = Forest, fontSize = 26.sp, fontWeight = FontWeight.Bold) } }
        Text("Edit your profile", fontWeight = FontWeight.Bold)
        OutlinedTextField(displayName, { displayName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Display name") }, singleLine = true)
        OutlinedTextField(username, { username = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Username (3–24 letters, numbers or _)") }, singleLine = true)
        OutlinedTextField(bio, { bio = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Bio") }, minLines = 2)
        Button(onClick = { onProfileEdit(username.trim(), bio.trim(), displayName.trim()) }, enabled = displayName.isNotBlank() && username.matches(Regex("^[A-Za-z0-9_]{3,24}$")), modifier = Modifier.fillMaxWidth()) { Text("Save profile") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatCard("Visited", visited.toString(), Modifier.weight(1f)); StatCard("Saved", saved.toString(), Modifier.weight(1f)) }
        Text("Profile privacy", fontWeight = FontWeight.Bold)
        listOf("private", "friends", "public").forEach { value ->
            Row(Modifier.fillMaxWidth().clickable { onPrivacy(value) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = visibility == value, onClick = { onPrivacy(value) })
                Column { Text(value.replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.Medium); Text(when(value){"private"->"Only you can see your profile";"friends"->"Only accepted friends can see it";else->"Anyone signed in can see it"}, color = Muted, fontSize = 12.sp) }
            }
        }
        OutlinedButton(onClick = onEnableNotifications, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.NotificationsActive, null); Spacer(Modifier.width(8.dp)); Text("Enable notifications") }
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Logout, null); Spacer(Modifier.width(8.dp)); Text("Sign out") }
    }
}

@Composable
private fun PlaceDetailsDialog(place: PlaceDto, visibility: String, onVisibility: (String) -> Unit, collections: JSONArray, reviews: JSONArray, media: JSONArray, photos: List<String>, onDismiss: () -> Unit, onAddToCollection: (String) -> Unit, onReview: (Int, String) -> Unit, onMedia: (String, String) -> Unit, onPhoto: (Uri) -> Unit) {
    var rating by remember { mutableIntStateOf(5) }
    var review by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf("instagram") }
    var url by remember { mutableStateOf("") }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) onPhoto(uri) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(place.name) }, text = {
        Column(Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(place.address, color = Muted)
            if (photos.isNotEmpty()) {
                Text("Photos", fontWeight = FontWeight.Bold)
                photos.forEach { imageUrl ->
                    AsyncImage(model = imageUrl, contentDescription = "Place photo", modifier = Modifier.fillMaxWidth().height(150.dp))
                }
            }
            if (reviews.length() > 0) {
                Text("Reviews", fontWeight = FontWeight.Bold)
                (0 until reviews.length()).forEach { i ->
                    val item = reviews.optJSONObject(i) ?: return@forEach
                    Text("★ " + item.optInt("rating") + "  " + item.optString("body"), fontSize = 13.sp)
                }
            }
            if (media.length() > 0) {
                Text("Shared links", fontWeight = FontWeight.Bold)
                val context = LocalContext.current
                (0 until media.length()).forEach { i ->
                    val item = media.optJSONObject(i) ?: return@forEach
                    val link = item.optString("url")
                    Text(item.optString("provider") + " · Open link", color = Forest, modifier = Modifier.clickable {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                    })
                }
            }
            if (collections.length() > 0) {
                Text("Add to a collection", fontWeight = FontWeight.Bold)
                (0 until collections.length()).forEach { i ->
                    val collection = collections.optJSONObject(i) ?: return@forEach
                    TextButton(onClick = { onAddToCollection(collection.optString("id")) }) { Icon(Icons.Default.CollectionsBookmark, null); Spacer(Modifier.width(6.dp)); Text(collection.optString("name")) }
                }
            }
            Text("Add a review", fontWeight = FontWeight.Bold)
            Row { (1..5).forEach { n -> IconButton(onClick = { rating = n }) { Icon(Icons.Default.Star, "Rating $n", tint = if (n <= rating) Color(0xFFD49A39) else Muted) } } }
            OutlinedTextField(review, { review = it }, label = { Text("What did you think?") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Text("Share visibility")
            Row { listOf("private", "friends", "public").forEach { v -> FilterChip(selected = visibility == v, onClick = { onVisibility(v) }, label = { Text(v) }, modifier = Modifier.padding(end = 4.dp)) } }
            Button(onClick = { onReview(rating, review) }, modifier = Modifier.fillMaxWidth()) { Text("Save review") }
            Divider()
            Text("Add an Instagram or YouTube link", fontWeight = FontWeight.Bold)
            Row { FilterChip(provider == "instagram", { provider = "instagram" }, label = { Text("Instagram") }); Spacer(Modifier.width(8.dp)); FilterChip(provider == "youtube", { provider = "youtube" }, label = { Text("YouTube") }) }
            OutlinedTextField(url, { url = it }, label = { Text("Paste link") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedButton(onClick = { onMedia(provider, url) }, enabled = url.startsWith("https://"), modifier = Modifier.fillMaxWidth()) { Text("Save link") }
            OutlinedButton(onClick = { photoPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.AddAPhoto, null); Spacer(Modifier.width(8.dp)); Text("Upload photo") }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

@Composable
private fun AddPlaceDialog(name: String, onName: (String) -> Unit, address: String, onAddress: (String) -> Unit, category: String, onCategory: (String) -> Unit, description: String, onDescription: (String) -> Unit, visibility: String, onVisibility: (String) -> Unit, onDismiss: () -> Unit, onAdd: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add a place") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, onName, label = { Text("Place name") }, singleLine = true)
            OutlinedTextField(address, onAddress, label = { Text("Address") }, singleLine = true)
            OutlinedTextField(category, onCategory, label = { Text("Category") }, singleLine = true)
            OutlinedTextField(description, onDescription, label = { Text("Your note") }, minLines = 2)
            Text("Who can see this?")
            Row { listOf("private", "friends", "public").forEach { v -> FilterChip(visibility == v, { onVisibility(v) }, label = { Text(v) }, modifier = Modifier.padding(end = 4.dp)) } }
        }
    }, confirmButton = { TextButton(onClick = onAdd, enabled = name.isNotBlank()) { Text("Add place") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun CollectionDialog(name: String, onName: (String) -> Unit, description: String, onDescription: (String) -> Unit, visibility: String, onVisibility: (String) -> Unit, onDismiss: () -> Unit, onCreate: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New collection") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, onName, label = { Text("Collection name") }, singleLine = true)
            OutlinedTextField(description, onDescription, label = { Text("Description") })
            Row { listOf("private", "friends", "public").forEach { v -> FilterChip(visibility == v, { onVisibility(v) }, label = { Text(v) }, modifier = Modifier.padding(end = 4.dp)) } }
        }
    }, confirmButton = { TextButton(onClick = onCreate, enabled = name.isNotBlank()) { Text("Create") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun PeopleDialog(query: String, onQuery: (String) -> Unit, people: JSONArray, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    val rows = (0 until people.length()).mapNotNull { people.optJSONObject(it) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Find people") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, onQuery, label = { Text("Public username or name") }, singleLine = true)
            LazyColumn(Modifier.heightIn(max = 300.dp)) {
                items(rows) { p -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(p.optString("display_name"), fontWeight = FontWeight.Bold); Text("@${p.optString("username")}", color = Muted, fontSize = 12.sp) }
                    TextButton(onClick = { onAdd(p.optString("id")) }) { Text("Add") }
                } }
            }
            if (query.length >= 2 && rows.isEmpty()) Text("No public profiles found.", color = Muted)
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = Color.White, shape = RoundedCornerShape(15.dp), modifier = modifier) { Column(Modifier.padding(14.dp)) { Text(value, fontSize = 25.sp, color = Forest, fontWeight = FontWeight.Bold); Text(label, color = Muted, fontSize = 12.sp) } }
}
@Composable
private fun CardRow(title: String, subtitle: String, trailing: @Composable (() -> Unit)? = null) {
    Surface(color = Color.White, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Muted, fontSize = 12.sp) }
            trailing?.invoke()
        }
    }
}
@Composable
private fun EmptyState(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.Explore, null, tint = Forest, modifier = Modifier.size(34.dp))
        Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        Text(body, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
@Composable
private fun MessageStrip(text: String, isError: Boolean, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (isError) Color(0xFFFFE8E5) else Color(0xFFE3EEE5)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, modifier = Modifier.weight(1f), fontSize = 12.sp, color = if (isError) Color(0xFF9B342B) else Forest)
        IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, "Close", modifier = Modifier.size(16.dp)) }
    }
}
