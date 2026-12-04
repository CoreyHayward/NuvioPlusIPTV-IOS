package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.sharing.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class SharingUiState(val scope:CoroutineScope) {
 var category by mutableStateOf<SharingCategory?>(null);var field by mutableStateOf<SharingField?>(null)
 var copy by mutableStateOf(false);var source by mutableIntStateOf(SharingController.activeProfile)
 var targets by mutableStateOf(setOf<Int>());var selected by mutableStateOf(setOf<String>())
 var preview by mutableStateOf<SharingCopyPreview?>(null);var picker by mutableStateOf<String?>(null)
 var query by mutableStateOf("");var search by mutableStateOf(false)
 var profiles by mutableStateOf(listOf<SharingProfile>());var rules by mutableStateOf(SharingPolicy.current)
 var busy by mutableStateOf(false);var message by mutableStateOf<String?>(null)
 val route get()="$copy:${category?.name}:${field?.id}:$picker:${preview!=null}:$search"
 val title get()=when {picker=="source"->"Copy from";picker=="targets"->"Copy to";picker=="scope"->"Use this setting for";preview!=null->"Review copy";field!=null->field!!.category.headerTitle;category!=null->category!!.headerTitle;copy->"Copy settings";search->"Search settings";else->"Sharing"}
 val canBack get()=picker!=null || field!=null || category!=null || preview!=null || copy || search
 fun back() { when {picker!=null->picker=null;field!=null->field=null;category!=null->{category=null;query="";search=false};preview!=null->preview=null;copy->copy=false;search->{search=false;query=""}} }
 fun run(mutates:Boolean=true,action:suspend ()->Unit) {scope.launch {SharingController.run(mutates,action)}}
}
@Composable
internal fun rememberSharingUiState(active:Boolean):SharingUiState {
 val scope=rememberCoroutineScope();val state=remember {SharingUiState(scope)}
 val rules by SharingController.rules.collectAsState();val busy by SharingController.busy.collectAsState();val message by SharingController.message.collectAsState()
 SideEffect {state.rules=rules;state.busy=busy;state.message=message}
 LaunchedEffect(active) {if(active) state.profiles=SharingController.profiles()}
 PlatformBackHandler(enabled=active && (state.canBack || busy)) {if(!busy) state.back()}
 return state
}
internal fun LazyListScope.sharingSettingsContent(s:SharingUiState,isTablet:Boolean) {
 fun row(key:String,title:String,description:String?,enabled:Boolean=true,onClick:()->Unit) {
  item(key) {SettingsGroup(isTablet) {SettingsNavigationRow(title,description,isTablet=isTablet,enabled=enabled,onClick=onClick)}}
 }
 val active=SharingController.activeProfile
 if(!SharingPlatform.available) {row("unsupported","Sharing & profiles","These controls are available on Android.") {};return}
 if(s.message!=null) row("sharing-message",s.message!!,"Tap to dismiss") {SharingController.message.value=null}
 when {
  s.picker!=null -> {
   when(s.picker) {
    "scope"->SharingScope.entries.forEach {value->row("scope-$value",if(value==SharingScope.THIS_PROFILE) "This profile" else "All profiles",if(value==SharingScope.ALL_PROFILES) "Keep this setting linked across profiles on this device." else "Let this profile keep its own choice.",!s.busy && (value==SharingScope.THIS_PROFILE || active==1 || s.field?.id in s.rules.allProfiles)) {
     val field=s.field!!;s.run {SharingController.setScope(field,value);s.picker=null}
    }}
    "source"->s.profiles.forEach {p->row("source-${p.id}",p.name,null) {s.source=p.id;s.targets=s.targets-p.id;s.picker=null}}
    "targets"->{
     s.profiles.filter {it.id!=s.source}.forEach {p->item("target-${p.id}") {SettingsGroup(isTablet) {SettingsSwitchRow(p.name,checked=p.id in s.targets,isTablet=isTablet) {on->s.targets=if(on) s.targets+p.id else s.targets-p.id}}}}
     row("targets-done","Done",null) {s.picker=null}
    }
   }
  }
  s.preview!=null -> {
   val p=s.preview!!
   row("summary","${p.source.name} to ${p.targets.joinToString {it.name}}","${p.fields.size} ${if(p.fields.size==1) "selected setting" else "selected settings"}. Unselected settings, history and reminders stay as they are.") {}
   items(p.fields,key={"review-${it.id}"}) {f->SettingsGroup(isTablet) {SettingsNavigationRow(f.label,f.category.title,isTablet=isTablet,onClick={s.preview=null;s.category=f.category;s.search=false;s.query=""})}}
   row("apply","Apply copy",null,!s.busy) {s.run {SharingController.apply(p);s.preview=null;s.copy=false;s.selected=emptySet()}}
  }
  s.field!=null -> {
   val f=s.field!!
   item("field") {Text(f.label,style=MaterialTheme.typography.titleMedium,color=MaterialTheme.nuvio.colors.textPrimary)}
   if(f.ownerManaged) row("managed","Managed separately",f.deviceOnly,false) {}
   else {
    item("field-controls") {
     val rules by SharingController.rules.collectAsState()
     val busy by SharingController.busy.collectAsState()
     SettingsGroup(isTablet) {
      SettingsNavigationRow("Use this setting for: "+if(rules.scope(f,active)==SharingScope.ALL_PROFILES) "All profiles" else "This profile",if(f.profiled) "All profiles use a shared default. Profiles that choose This profile keep an override." else "Already applies to every profile on this device.",isTablet=isTablet,enabled=f.profiled && !busy,onClick={s.picker="scope"})
      SettingsGroupDivider(isTablet)
      if(f.deviceOnly!=null) SettingsNavigationRow("Kept on this device",f.deviceOnly,isTablet=isTablet,enabled=false,onClick={})
      else SettingsSwitchRow("Sync devices",if(f.performance) "Off by default: can affect speed, memory, storage or device compatibility." else "Share this preference with the same profile on your other devices.",rules.canSync(f,active),enabled=!busy,isTablet=isTablet) {on->s.run {SharingController.setSync(f,on)}}
     }
    }
   }
  }
  s.category!=null || s.search -> {
   item("search") {OutlinedTextField(s.query,{s.query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,label={androidx.compose.material3.Text("Search settings")})}
   val rows=SharingCatalog.fields.filter {(s.category==null || it.category==s.category) && (s.query.isBlank() || (it.label+" "+it.section).contains(s.query,true)) && (!s.copy || it.canCopy)}
   items(rows,key={it.id}) {f->SettingsGroup(isTablet) {
    val currentRules by SharingController.rules.collectAsState()
    if(s.copy) SettingsSwitchRow(f.label,f.section,f.id in s.selected,enabled=!s.busy,isTablet=isTablet) {on->s.selected=if(on) s.selected+f.id else s.selected-f.id}
    else SettingsNavigationRow(f.label,f.section+" / "+if(f.ownerManaged) "Managed separately" else if(f.deviceOnly!=null) "Device only" else (if(currentRules.scope(f,active)==SharingScope.ALL_PROFILES) "All profiles" else "This profile")+" / "+if(currentRules.canSync(f,active)) "Sync on" else "Sync off",isTablet=isTablet,onClick={s.field=f})
   }}
   if(s.copy) row("select-done","Done selecting","${s.selected.size} selected") {s.category=null;s.search=false;s.query=""}
  }
  else -> {
   if(s.copy) {
    row("source","Copy from",s.profiles.firstOrNull {it.id==s.source}?.name ?: "Main profile",!s.busy) {s.picker="source"}
    row("targets","Copy to",s.profiles.filter {it.id in s.targets}.joinToString {it.name}.ifEmpty {"Choose profiles"},!s.busy) {s.picker="targets"}
   } else {
    item("intro") {Text("Choose who uses each setting and whether it travels to your other devices.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
    row("copy","Copy settings","Make a one-time copy to another profile.",active==1 && !s.busy) {s.copy=true}
    row("find","Search settings","Find a setting by name.") {s.search=true}
   }
   if(s.copy) row("review","Review copy","${s.selected.size} ${if(s.selected.size==1) "setting" else "settings"} selected",!s.busy && s.selected.isNotEmpty() && s.targets.isNotEmpty()) {
    s.run(mutates=false) {s.preview=SharingController.copier.preview(s.source,s.targets,s.selected.mapNotNull(SharingCatalog.byId::get),SharingPolicy.current)}
   }
   val categories=SharingCategory.entries.filter {c->SharingCatalog.fields.any {it.category==c && (!s.copy || it.canCopy)}}
   item("categories") {SettingsGroup(isTablet) {
    categories.forEachIndexed {index,c->
     if(index>0) SettingsGroupDivider(isTablet)
     val count=SharingCatalog.fields.count {it.category==c && (!s.copy || it.id in s.selected)}
     SettingsNavigationRow(c.title,if(s.copy) "$count selected" else if(count==1) "1 setting" else "$count settings",isTablet=isTablet,onClick={s.category=c})
    }
   }}
  }
 }
}
