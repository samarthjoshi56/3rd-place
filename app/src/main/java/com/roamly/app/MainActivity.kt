package com.roamly.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Green = Color(0xFF386B53)
private val Cream = Color(0xFFF5F4EE)
private val Muted = Color(0xFF78817B)
data class Place(val name:String,val area:String,val category:String,val rating:String,val note:String,var visited:Boolean=false,var saved:Boolean=false)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) { super.onCreate(savedInstanceState); setContent { RoamlyApp() } }
}

@Composable
fun RoamlyApp() {
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newArea by remember { mutableStateOf("") }
    var places by remember { mutableStateOf(listOf(
        Place("Misu","Indiranagar, Bengaluru","Asian restaurant","4.6","Great food and a warm atmosphere.",saved=true),
        Place("Third Wave Coffee","100 Feet Road, Indiranagar","Cafe","4.2","Good coffee for a work session."),
        Place("Lalbagh Botanical Garden","Mavalli, Bengaluru","Outdoors","4.8","A quiet place for a long walk.",visited=true),
        Place("Toit","Indiranagar, Bengaluru","Food and social","4.4","A popular place for an evening.")
    )) }
    val titles = listOf("Explore","Saved","Friends","Journal","Profile")
    MaterialTheme(colorScheme=lightColorScheme(primary=Green,background=Cream,surface=Color.White)) {
        Scaffold(containerColor=Cream,topBar={
            Row(Modifier.fillMaxWidth().padding(22.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("ROAMLY",color=Green,fontSize=12.sp,fontWeight=FontWeight.Bold,letterSpacing=3.sp); Text(titles[tab],fontSize=27.sp,fontWeight=FontWeight.Bold) }
                Surface(shape=CircleShape,color=Color(0xFFE4EAE2),modifier=Modifier.size(42.dp)) { Box(contentAlignment=Alignment.Center) { Text("S",color=Green,fontWeight=FontWeight.Bold) } }
            }
        },bottomBar={
            NavigationBar(containerColor=Color.White) {
                val icons=listOf(Icons.Default.Explore,Icons.Default.Bookmark,Icons.Default.People,Icons.Default.MenuBook,Icons.Default.Person)
                titles.forEachIndexed { i,t -> NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Icon(icons[i],contentDescription=t)},label={Text(t,fontSize=10.sp)}) }
            }
        },floatingActionButton={ if(tab==0||tab==3) FloatingActionButton(onClick={showAdd=true},containerColor=Green,contentColor=Color.White){Icon(Icons.Default.Add,"Add place")} }) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                when(tab) {
                    0 -> Explore(places,query,{query=it},{p->places=places.map{if(it.name==p.name)it.copy(saved=!it.saved)else it}},{p->places=places.map{if(it.name==p.name)it.copy(visited=true)else it}})
                    1 -> PlaceList(places.filter{it.saved},"Your saved places","Save places from Explore to build your list.")
                    2 -> Friends()
                    3 -> PlaceList(places.filter{it.visited},"Your place journal","Places you mark as visited will appear here.")
                    else -> Profile(places.count{it.visited},places.count{it.saved})
                }
            }
        }
        if(showAdd) AlertDialog(onDismissRequest={showAdd=false},title={Text("Add a place")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newName,{newName=it},label={Text("Place name")},singleLine=true)
                OutlinedTextField(newArea,{newArea=it},label={Text("Area or city")},singleLine=true)
            }
        },confirmButton={TextButton(onClick={
            if(newName.isNotBlank()) places=listOf(Place(newName.trim(),newArea.ifBlank{"Location not set"},"New place","—","Added to your Roamly list."))+places
            newName="";newArea="";showAdd=false
        }){Text("Add place")}},dismissButton={TextButton(onClick={showAdd=false}){Text("Cancel")}})
    }
}

@Composable
fun Explore(places:List<Place>,query:String,onQuery:(String)->Unit,onSave:(Place)->Unit,onVisit:(Place)->Unit) {
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(query,onQuery,Modifier.fillMaxWidth().padding(horizontal=20.dp),placeholder={Text("Search places, cafes, areas...")},leadingIcon={Icon(Icons.Default.Search,null)},shape=RoundedCornerShape(16.dp),singleLine=true)
        Spacer(Modifier.height(14.dp))
        Surface(color=Color(0xFFE2E8DE),shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth().padding(horizontal=20.dp).height(190.dp)) {
            Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("INDIRANAGAR",color=Green,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp);Icon(Icons.Default.MyLocation,null,tint=Green)}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround){MapPin("Cafe",Green);MapPin("Food",Color(0xFFB87948));MapPin("Saved",Color(0xFF687DA6))}
                Text("Explore your city  ↗",color=Green,fontSize=12.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically){Text("Places around you",fontWeight=FontWeight.Bold,fontSize=19.sp,modifier=Modifier.weight(1f));Text("BENGALURU",color=Muted,fontSize=10.sp,fontWeight=FontWeight.Bold)}
        LazyColumn(contentPadding=PaddingValues(start=20.dp,end=20.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){items(places.filter{it.name.contains(query,true)||it.area.contains(query,true)||it.category.contains(query,true)}){PlaceCard(it,onSave,onVisit)}}
    }
}
@Composable fun MapPin(label:String,color:Color){Column(horizontalAlignment=Alignment.CenterHorizontally){Surface(color=color,shape=CircleShape,modifier=Modifier.size(34.dp)){Box(contentAlignment=Alignment.Center){Icon(Icons.Default.Place,null,tint=Color.White)}};Text(label,fontSize=10.sp)}}
@Composable
fun PlaceCard(p:Place,onSave:(Place)->Unit,onVisit:(Place)->Unit) {
    Surface(color=Color.White,shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Surface(color=Color(0xFFE9EEE8),shape=RoundedCornerShape(12.dp),modifier=Modifier.size(48.dp)){Box(contentAlignment=Alignment.Center){Icon(Icons.Default.Place,null,tint=Green)}}
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)){Text(p.name,fontWeight=FontWeight.Bold,fontSize=16.sp);Text(p.area,color=Muted,fontSize=12.sp);Text(p.category,color=Green,fontSize=11.sp)}
                Text("★ ${p.rating}",color=Color(0xFF9A6C2F),fontWeight=FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp));Text(p.note,color=Muted,fontSize=13.sp)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(if(p.visited)"VISITED" else "NOT VISITED",color=if(p.visited)Green else Muted,fontSize=10.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                TextButton(onClick={onSave(p)}){Text(if(p.saved)"Saved" else "Save")}
                TextButton(onClick={onVisit(p)}){Text(if(p.visited)"Visited" else "I went")}
            }
        }
    }
}
@Composable
fun PlaceList(places:List<Place>,heading:String,empty:String) {
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp)){Text(heading,fontSize=17.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(12.dp));if(places.isEmpty())Text(empty,color=Muted) else LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp)){items(places){PlaceCard(it,{},{})}}}
}
@Composable
fun Friends() {
    Column(Modifier.fillMaxSize().padding(22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Text("Your circle",fontSize=21.sp,fontWeight=FontWeight.Bold);Text("Place recommendations from people you trust will appear here.",color=Muted)
        Surface(color=Color.White,shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(18.dp)){Icon(Icons.Default.People,null,tint=Green,modifier=Modifier.size(30.dp));Spacer(Modifier.height(10.dp));Text("Bring your friends to Roamly",fontWeight=FontWeight.Bold);Text("Friend connections and shared reviews will be enabled when cloud accounts are connected.",color=Muted,fontSize=13.sp)}}
    }
}
@Composable
fun Profile(visited:Int,saved:Int) {
    Column(Modifier.fillMaxSize().padding(22.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Surface(color=Color(0xFFE4EAE2),shape=CircleShape,modifier=Modifier.size(68.dp)){Box(contentAlignment=Alignment.Center){Text("S",color=Green,fontSize=28.sp,fontWeight=FontWeight.Bold)}}
        Text("Your Roamly profile",fontSize=22.sp,fontWeight=FontWeight.Bold);Text("A little record of everywhere you go.",color=Muted)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){Stat("Visited",visited.toString(),Modifier.weight(1f));Stat("Saved",saved.toString(),Modifier.weight(1f))}
        Text("Cloud sync and account settings will be connected in the Supabase milestone.",color=Muted,fontSize=13.sp)
    }
}
@Composable fun Stat(label:String,value:String,modifier:Modifier=Modifier){Surface(color=Color.White,shape=RoundedCornerShape(16.dp),modifier=modifier){Column(Modifier.padding(16.dp)){Text(value,fontSize=25.sp,fontWeight=FontWeight.Bold,color=Green);Text(label,color=Muted,fontSize=12.sp)}}}
