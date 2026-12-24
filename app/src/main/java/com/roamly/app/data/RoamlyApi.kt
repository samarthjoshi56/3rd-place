package com.roamly.app.data

import com.roamly.app.BuildConfig

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Session(val accessToken:String,val refreshToken:String,val userId:String,val email:String)
data class PlaceDto(
    val id:String, val name:String, val address:String, val category:String,
    val description:String, val latitude:Double?, val longitude:Double?,
    val rating:Double?=null, val saved:Boolean=false, val visited:Boolean=false
)

class RoamlyApi(context:Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "roamly_session_secure",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    private val client=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).build()
    private val jsonType="application/json; charset=utf-8".toMediaType()
    private val base=BuildConfig.SUPABASE_URL.trimEnd('/')
    private val key=BuildConfig.SUPABASE_PUBLISHABLE_KEY
    fun realtimeUrl():String = base.replaceFirst("https://","wss://").replaceFirst("http://","ws://")
    fun publishableKey():String = key
    var session:Session?=restore(); private set
    private fun restore():Session? {
        val a=prefs.getString("access",null)?:return null
        val r=prefs.getString("refresh",null)?:return null
        val id=prefs.getString("uid",null)?:return null
        return Session(a,r,id,prefs.getString("email","")?:"")
    }
    private fun save(s:Session) { session=s; prefs.edit().putString("access",s.accessToken).putString("refresh",s.refreshToken).putString("uid",s.userId).putString("email",s.email).apply() }
    fun signOut(){
        val current=session
        if(current!=null) runCatching {
            val req=Request.Builder().url("$"+"base/auth/v1/logout").header("apikey",key).header("Authorization","Bearer "+current.accessToken).post("{}".toRequestBody(jsonType)).build()
            client.newCall(req).execute().close()
        }
        session=null
        prefs.edit().clear().apply()
    }
    private fun request(path:String,method:String="GET",body:JSONObject?=null,auth:Boolean=true,prefer:String?=null,retry:Boolean=true):JSONObject {
        val b=Request.Builder().url("$base$path").header("apikey",key).header("Accept","application/json")
        if(auth) b.header("Authorization","Bearer ${session?.accessToken ?: key}") else b.header("Authorization","Bearer $key")
        if(prefer!=null)b.header("Prefer",prefer)
        val rb=body?.toString()?.toRequestBody(jsonType)
        when(method){ "POST"->b.post(rb?: "{}".toRequestBody(jsonType));"PATCH"->b.patch(rb?: "{}".toRequestBody(jsonType));"DELETE"->b.delete(rb);else->b.get() }
        client.newCall(b.build()).execute().use { response ->
            val raw=response.body?.string().orEmpty()
            if(response.code == 401 && auth && retry && refreshSession()) return request(path,method,body,auth,prefer,false)
            if(!response.isSuccessful) throw IOException("HTTP ${response.code}: ${raw.take(500)}")
            return if(raw.isBlank()) JSONObject() else if(raw.startsWith("[")) JSONObject().put("data",JSONArray(raw)) else JSONObject(raw)
        }
    }
    private fun auth(path:String,payload:JSONObject):JSONObject {
        val req=Request.Builder().url("$base/auth/v1/$path").header("apikey",key).header("Content-Type","application/json").post(payload.toString().toRequestBody(jsonType)).build()
        client.newCall(req).execute().use { r -> val raw=r.body?.string().orEmpty(); if(!r.isSuccessful)throw IOException(raw);return JSONObject(raw) }
    }
    fun sendPasswordReset(email:String) {
        val req=Request.Builder().url("$"+"base/auth/v1/recover").header("apikey",key).header("Content-Type","application/json").post(JSONObject().put("email",email).toString().toRequestBody(jsonType)).build()
        client.newCall(req).execute().use { r -> val raw=r.body?.string().orEmpty(); if(!r.isSuccessful)throw IOException(raw) }
    }
    fun signIn(email:String,password:String):Session {
        val o=auth("token?grant_type=password",JSONObject().put("email",email).put("password",password))
        val u=o.getJSONObject("user"); val s=Session(o.getString("access_token"),o.getString("refresh_token"),u.getString("id"),email);save(s);return s
    }
    fun signUp(email:String,password:String,name:String):Session? {
        val o=auth("signup",JSONObject().put("email",email).put("password",password).put("data",JSONObject().put("display_name",name)))
        if(!o.has("access_token"))return null
        val u=o.getJSONObject("user");val s=Session(o.getString("access_token"),o.getString("refresh_token"),u.getString("id"),email);save(s);return s
    }
    fun refreshSession():Boolean {
        val old=session?:return false
        return try { val o=auth("token?grant_type=refresh_token",JSONObject().put("refresh_token",old.refreshToken));val u=o.getJSONObject("user");save(Session(o.getString("access_token"),o.getString("refresh_token"),u.getString("id"),old.email));true }catch(_:Exception){signOut();false}
    }
    fun get(path:String)=request(path)
    fun post(table:String,obj:JSONObject,prefer:String="return=representation")=request("/rest/v1/$table","POST",obj,prefer=prefer)
    fun patch(table:String,filter:String,obj:JSONObject)=request("/rest/v1/$table?$filter","PATCH",obj,prefer="return=representation")
    fun delete(table:String,filter:String)=request("/rest/v1/$table?$filter","DELETE")
    fun rpc(name:String,obj:JSONObject)=request("/rest/v1/rpc/$name","POST",obj)
    fun upload(path:String,bytes:ByteArray,mime:String):String {
        val s=session?:throw IOException("Sign in required")
        val req=Request.Builder().url("$base/storage/v1/object/roamly-photos/$path").header("apikey",key).header("Authorization","Bearer ${s.accessToken}").header("Content-Type",mime).header("x-upsert","true").post(bytes.toRequestBody(mime.toMediaType())).build()
        client.newCall(req).execute().use { r->val raw=r.body?.string().orEmpty();if(!r.isSuccessful)throw IOException(raw)}
        return "$base/storage/v1/object/authenticated/roamly-photos/$path"
    }
    fun signedUrl(path:String):String {
        val s=session?:return ""
        val payload=JSONObject().put("expiresIn",3600)
        val req=Request.Builder().url("$base/storage/v1/object/sign/roamly-photos/$path").header("apikey",key).header("Authorization","Bearer ${s.accessToken}").post(payload.toString().toRequestBody(jsonType)).build()
        client.newCall(req).execute().use { r->val raw=r.body?.string().orEmpty();if(!r.isSuccessful)throw IOException(raw);return base+"/storage/v1"+JSONObject(raw).getString("signedURL") }
    }
    fun photon(query:String):JSONArray {
        val url=HttpUrl.Builder().scheme("https").host("photon.komoot.io").addPathSegment("api").addQueryParameter("q",query).addQueryParameter("limit","12").build()
        val req=Request.Builder().url(url).header("User-Agent","Roamly-Android/0.3.0").build()
        client.newCall(req).execute().use { r->if(!r.isSuccessful)throw IOException("Place search failed");return JSONObject(r.body?.string().orEmpty()).optJSONArray("features")?:JSONArray() }
    }
    fun parsePlaces(array:JSONArray):List<PlaceDto> {
        val out=mutableListOf<PlaceDto>()
        for(i in 0 until array.length()){val x=array.optJSONObject(i)?:continue;val p=x.optJSONObject("properties")?:continue;val c=x.optJSONObject("geometry")?.optJSONArray("coordinates")
            val name=p.optString("name").ifBlank{p.optString("street").ifBlank{"Place"}}
            val addr=listOf(p.optString("street"),p.optString("city"),p.optString("state")).filter{it.isNotBlank()}.distinct().joinToString(", ")
            out.add(PlaceDto("photon:$i:$name",name,addr,p.optString("osm_value","place"),"",c?.optDouble(1),c?.optDouble(0)))
        };return out
    }
    fun loadPlaces():List<PlaceDto> {
        val s=session?:return emptyList()
        val raw=get("/rest/v1/places?select=id,name,address,category,description,latitude,longitude&order=created_at.desc&limit=100").optJSONArray("data")?:JSONArray()
        val saved=get("/rest/v1/saved_places?select=place_id&user_id=eq.${s.userId}").optJSONArray("data")?:JSONArray()
        val visited=get("/rest/v1/visits?select=place_id&user_id=eq.${s.userId}").optJSONArray("data")?:JSONArray()
        val reviewRows=get("/rest/v1/reviews?select=place_id,rating&limit=500").optJSONArray("data")?:JSONArray()
        val saves=(0 until saved.length()).mapNotNull{saved.optJSONObject(it)?.optString("place_id")}.toSet()
        val visits=(0 until visited.length()).mapNotNull{visited.optJSONObject(it)?.optString("place_id")}.toSet()
        val ratingGroups=(0 until reviewRows.length()).mapNotNull{reviewRows.optJSONObject(it)}.groupBy{it.optString("place_id")}
        return (0 until raw.length()).mapNotNull{i->
            val o=raw.optJSONObject(i)?:return@mapNotNull null
            val id=o.getString("id")
            val ratings=ratingGroups[id].orEmpty().map{it.optInt("rating")}
            PlaceDto(id,o.optString("name"),o.optString("address"),o.optString("category"),o.optString("description"),
                if(o.isNull("latitude"))null else o.optDouble("latitude"),
                if(o.isNull("longitude"))null else o.optDouble("longitude"),
                ratings.takeIf{it.isNotEmpty()}?.average(),id in saves,id in visits)
        }
    }
    fun createPlace(p:PlaceDto,visibility:String="private"):String {
        val s=session?:throw IOException("Sign in required")
        val o=JSONObject().put("created_by",s.userId).put("name",p.name).put("address",p.address).put("category",p.category).put("description",p.description).put("visibility",visibility)
        if(p.latitude!=null&&p.longitude!=null)o.put("latitude",p.latitude).put("longitude",p.longitude).put("location","SRID=4326;POINT(${p.longitude} ${p.latitude})")
        val arr=post("places",o).optJSONArray("data")?:throw IOException("Place was not created")
        val id=arr.getJSONObject(0).getString("id")
        runCatching { post("activity_events",JSONObject().put("actor_id",s.userId).put("event_type","created_place").put("place_id",id).put("visibility",visibility)) }
        return id
    }
    fun savePlace(id:String){val s=session?:throw IOException("Sign in required");post("saved_places",JSONObject().put("user_id",s.userId).put("place_id",id),"resolution=merge-duplicates,return=minimal");runCatching{post("activity_events",JSONObject().put("actor_id",s.userId).put("event_type","saved").put("place_id",id).put("visibility","private"))}}
    fun visitPlace(id:String,note:String="",visibility:String="private"){val s=session?:throw IOException("Sign in required");post("visits",JSONObject().put("user_id",s.userId).put("place_id",id).put("note",note).put("visibility",visibility));post("activity_events",JSONObject().put("actor_id",s.userId).put("event_type","visited").put("place_id",id).put("visibility",visibility))}
    fun review(id:String,rating:Int,body:String,visibility:String){val s=session?:throw IOException("Sign in required");val payload=JSONObject().put("user_id",s.userId).put("place_id",id).put("rating",rating).put("body",body).put("visibility",visibility);val existing=get("/rest/v1/reviews?select=id&user_id=eq.${s.userId}&place_id=eq.$id").optJSONArray("data");if(existing!=null&&existing.length()>0)patch("reviews","user_id=eq.${s.userId}&place_id=eq.$id",payload)else post("reviews",payload);runCatching{post("activity_events",JSONObject().put("actor_id",s.userId).put("event_type","reviewed").put("place_id",id).put("visibility",visibility))}}
    fun addMedia(id:String,provider:String,url:String){val s=session?:throw IOException("Sign in required");if(!MediaLinkValidator.isAllowed(provider,url))throw IOException("Enter a valid HTTPS Instagram or YouTube link.");post("media_links",JSONObject().put("owner_id",s.userId).put("place_id",id).put("provider",provider).put("url",url))}
    fun createCollection(name:String,description:String,visibility:String){val s=session?:throw IOException("Sign in required");val a=post("collections",JSONObject().put("owner_id",s.userId).put("name",name).put("description",description).put("visibility",visibility));val id=a.optJSONArray("data")?.optJSONObject(0)?.optString("id");if(!id.isNullOrBlank())post("activity_events",JSONObject().put("actor_id",s.userId).put("event_type","created_collection").put("visibility",visibility))}
    fun updatePrivacy(value:String){val s=session?:throw IOException("Sign in required");patch("profiles","id=eq.${s.userId}",JSONObject().put("visibility",value))}
    fun updateProfile(username:String,bio:String,displayName:String) {
        val s=session?:throw IOException("Sign in required")
        patch("profiles","id=eq.${s.userId}",JSONObject().put("username",username).put("bio",bio).put("display_name",displayName))
    }
    fun addToCollection(collectionId:String,placeId:String) {
        post("collection_places",JSONObject().put("collection_id",collectionId).put("place_id",placeId),"resolution=merge-duplicates,return=minimal")
    }
    fun removeSavedPlace(placeId:String) {
        val s=session?:throw IOException("Sign in required")
        delete("saved_places","user_id=eq.${s.userId}&place_id=eq.${placeId}")
    }
    fun removeFriendship(friendshipId:String) { delete("friendships","id=eq.${friendshipId}") }
    fun profile():JSONObject {val s=session?:return JSONObject();val a=get("/rest/v1/profiles?select=*&id=eq.${s.userId}").optJSONArray("data");return a?.optJSONObject(0)?:JSONObject()}
    fun findPeople(q:String):JSONArray=get("/rest/v1/profiles?select=id,username,display_name,bio&username=ilike.*$q*&limit=20").optJSONArray("data")?:JSONArray()
    fun sendFriend(id:String){val s=session?:throw IOException("Sign in required");post("friendships",JSONObject().put("requester_id",s.userId).put("addressee_id",id).put("status","pending"))}
    fun friends():JSONArray {
        val s=session?:return JSONArray()
        val rows=get("/rest/v1/friendships?select=*&or=(requester_id.eq.${s.userId},addressee_id.eq.${s.userId})&order=created_at.desc").optJSONArray("data")?:JSONArray()
        val ids=(0 until rows.length()).mapNotNull { i -> rows.optJSONObject(i)?.let { if(it.optString("requester_id")==s.userId) it.optString("addressee_id") else it.optString("requester_id") } }.distinct()
        if(ids.isEmpty())return rows
        val path="/rest/v1/profiles?select=id,username,display_name,bio&id=in.("+ids.joinToString(",")+")"
        val profiles=get(path).optJSONArray("data")?:JSONArray()
        val byId=(0 until profiles.length()).mapNotNull{profiles.optJSONObject(it)}.associateBy{it.optString("id")}
        for(i in 0 until rows.length()){val row=rows.optJSONObject(i)?:continue;val other=if(row.optString("requester_id")==s.userId)row.optString("addressee_id") else row.optString("requester_id");byId[other]?.let{row.put("profiles",it)}}
        return rows
    }
    fun searchPeople(q:String):JSONArray { val safe=q.replace("*","").replace(",","").trim(); if(safe.length<2)return JSONArray(); return get("/rest/v1/profiles?select=id,username,display_name,bio&visibility=eq.public&or=(username.ilike.*$safe*,display_name.ilike.*$safe*)&limit=20").optJSONArray("data")?:JSONArray() }
    fun profileFor(id:String):JSONObject { val a=get("/rest/v1/profiles?select=id,username,display_name,avatar_path,bio,visibility&id=eq.$id").optJSONArray("data");return a?.optJSONObject(0)?:JSONObject() }
    fun reviews(placeId:String):JSONArray=get("/rest/v1/reviews?select=*&place_id=eq.$placeId&order=created_at.desc").optJSONArray("data")?:JSONArray()
    fun media(placeId:String):JSONArray=get("/rest/v1/media_links?select=*&place_id=eq.$placeId&order=created_at.desc").optJSONArray("data")?:JSONArray()
    fun photos(placeId:String):JSONArray=get("/rest/v1/place_photos?select=*&place_id=eq.$placeId&order=created_at.desc").optJSONArray("data")?:JSONArray()
    fun respondFriend(id:String,accept:Boolean){if(accept)patch("friendships","id=eq.$id",JSONObject().put("status","accepted"))else delete("friendships","id=eq.$id")}
    fun feed():JSONArray {
        val events=get("/rest/v1/activity_events?select=*&order=created_at.desc&limit=50").optJSONArray("data")?:JSONArray()
        val ids=(0 until events.length()).mapNotNull { events.optJSONObject(it)?.optString("actor_id") }.distinct()
        if(ids.isEmpty())return events
        val profilePath = "/rest/v1/profiles?select=id,display_name,username&id=in.(" + ids.joinToString(",") + ")"
        val profiles=get(profilePath).optJSONArray("data")?:JSONArray()
        val byId=(0 until profiles.length()).mapNotNull{profiles.optJSONObject(it)}.associateBy{it.optString("id")}
        val placeIds=(0 until events.length()).mapNotNull{events.optJSONObject(it)?.optString("place_id")?.takeIf{v->v.isNotBlank() && v!="null"}}.distinct()
        val placeMap=if(placeIds.isEmpty()) emptyMap() else {
            val path="/rest/v1/places?select=id,name,address&id=in.("+placeIds.joinToString(",")+")"
            val rows=get(path).optJSONArray("data")?:JSONArray()
            (0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.associateBy{it.optString("id")}
        }
        for(i in 0 until events.length()) {
            val event=events.optJSONObject(i)?:continue
            byId[event.optString("actor_id")]?.let{event.put("profiles",it)}
            placeMap[event.optString("place_id")]?.let{event.put("places",it)}
        }
        return events
    }
    fun collections():JSONArray {val s=session?:return JSONArray();return get("/rest/v1/collections?select=*&owner_id=eq.${s.userId}&order=created_at.desc").optJSONArray("data")?:JSONArray()}
    fun addPhoto(placeId:String,bytes:ByteArray,mime:String,caption:String=""):String {
        val s=session?:throw IOException("Sign in required");val ext=if(mime=="image/png")"png" else if(mime=="image/webp")"webp" else "jpg";val path="${s.userId}/$placeId/${System.currentTimeMillis()}.$ext";upload(path,bytes,mime);post("place_photos",JSONObject().put("owner_id",s.userId).put("place_id",placeId).put("storage_path",path).put("caption",caption));return path
    }
}
