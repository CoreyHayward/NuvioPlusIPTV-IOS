package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.sync.SyncPart
import com.nuvio.app.features.livetv.sync.SyncParts
import com.nuvio.app.features.livetv.sync.LiveTvCloudSync
import com.nuvio.app.features.livetv.ui.syncPartDescription
import com.nuvio.app.features.livetv.ui.syncPartLabel
import com.nuvio.app.features.sharing.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private typealias Txt = @Composable () -> String

internal class SharingUiState(val scope:CoroutineScope) {
 var category by mutableStateOf<SharingCategory?>(null);var field by mutableStateOf<SharingField?>(null)
 var part by mutableStateOf<SyncPart?>(null)
 var copy by mutableStateOf(false);var source by mutableIntStateOf(SharingController.activeProfile)
 var targets by mutableStateOf(setOf<Int>());var selected by mutableStateOf(setOf<String>())
 var preview by mutableStateOf<SharingCopyPreview?>(null);var picker by mutableStateOf<String?>(null)
 var query by mutableStateOf("");var search by mutableStateOf(false)
 var profiles by mutableStateOf(listOf<SharingProfile>());var rules by mutableStateOf(SharingPolicy.current)
 var busy by mutableStateOf(false);var message by mutableStateOf<String?>(null)
 val route get()="$copy:${category?.name}:${part?.name}:${field?.id}:$picker:${preview!=null}:$search"
 @Composable fun title():String=when {
  picker=="source"->stringResource(Res.string.sharing_copy_from)
  picker=="targets"->stringResource(Res.string.sharing_copy_to)
  picker=="scope"->stringResource(Res.string.sharing_use_for)
  preview!=null->stringResource(Res.string.sharing_review_title)
  field!=null->stringResource(SharingStrings.categoryShort(field!!.category))
  part!=null->syncPartLabel(part!!)
  category!=null->stringResource(SharingStrings.categoryShort(category!!))
  copy->stringResource(Res.string.sharing_copy_title)
  search->stringResource(Res.string.sharing_search)
  else->stringResource(Res.string.settings_sharing_title)
 }
 val canBack get()=picker!=null || field!=null || part!=null || category!=null || preview!=null || copy || search
 fun back() { when {picker!=null->picker=null;field!=null->field=null;part!=null->part=null;category!=null->{category=null;query="";search=false};preview!=null->preview=null;copy->copy=false;search->{search=false;query=""}} }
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

@Composable private fun label(f:SharingField)=stringResource(SharingStrings.label(f))
@Composable private fun section(f:SharingField)=stringResource(SharingStrings.section(f.section))
@Composable private fun count(n:Int)=pluralStringResource(Res.plurals.sharing_settings_count,n,n)
@Composable private fun scopeValue(f:SharingField,rules:SharingRules,active:Int)=stringResource(if(!f.profiled || rules.scope(f,active)==SharingScope.ALL_PROFILES) Res.string.sharing_all_profiles else Res.string.sharing_this_profile)
@Composable private fun syncValue(f:SharingField,rules:SharingRules,active:Int)=stringResource(if(rules.canSync(f,active)) Res.string.sharing_syncs else Res.string.sharing_no_sync)

internal fun LazyListScope.sharingSettingsContent(s:SharingUiState,isTablet:Boolean) {
 fun row(key:String,title:Txt,description:Txt?,enabled:Boolean=true,onClick:()->Unit) {
  item(key) {SettingsGroup(isTablet) {SettingsNavigationRow(title(),description?.invoke(),isTablet=isTablet,enabled=enabled,onClick=onClick)}}
 }
 fun heading(key:String,text:Txt) {
  item(key) {NuvioSectionLabel(text=text(),modifier=Modifier.padding(top=12.dp,bottom=4.dp))}
 }
 val active=SharingController.activeProfile
 if(!SharingPlatform.available) {row("unsupported",{stringResource(Res.string.settings_sharing_title)},{stringResource(Res.string.sharing_unsupported)}) {};return}
 s.message?.let {m-> row("sharing-message",{stringResource(SharingMessages.of(m))},{stringResource(Res.string.sharing_dismiss)}) {SharingController.message.value=null} }
 when {
  s.picker!=null -> {
   when(s.picker) {
    "scope"->SharingScope.entries.forEach {value->row("scope-$value",{stringResource(if(value==SharingScope.THIS_PROFILE) Res.string.sharing_this_profile else Res.string.sharing_all_profiles)},{stringResource(if(value==SharingScope.ALL_PROFILES) Res.string.sharing_scope_all_note else Res.string.sharing_scope_this_note)},!s.busy && (value==SharingScope.THIS_PROFILE || active==1 || s.field?.id in s.rules.allProfiles)) {
     val field=s.field!!;s.run {SharingController.setScope(field,value);s.picker=null}
    }}
    "source"->s.profiles.forEach {p->row("source-${p.id}",{p.name},null) {s.source=p.id;s.targets=s.targets-p.id;s.picker=null}}
    "targets"->{
     s.profiles.filter {it.id!=s.source}.forEach {p->item("target-${p.id}") {SettingsGroup(isTablet) {SettingsSwitchRow(p.name,checked=p.id in s.targets,isTablet=isTablet) {on->s.targets=if(on) s.targets+p.id else s.targets-p.id}}}}
     row("targets-done",{stringResource(Res.string.sharing_done)},null) {s.picker=null}
    }
   }
  }
  s.preview!=null -> {
   val p=s.preview!!
   row("summary",{stringResource(Res.string.sharing_copy_direction,p.source.name,p.targets.joinToString {it.name})},{count(p.fields.size)+". "+stringResource(Res.string.sharing_copy_review_note)}) {}
   items(p.fields,key={"review-${it.id}"}) {f->SettingsGroup(isTablet) {SettingsNavigationRow(label(f),stringResource(SharingStrings.category(f.category)),isTablet=isTablet,onClick={s.preview=null;s.category=f.category;s.search=false;s.query=""})}}
   row("apply",{stringResource(Res.string.sharing_apply_copy)},null,!s.busy) {s.run {SharingController.apply(p);s.preview=null;s.copy=false;s.selected=emptySet()}}
  }
  s.field!=null -> {
   val f=s.field!!
   item("field") {Text(label(f),style=MaterialTheme.typography.titleMedium,color=MaterialTheme.nuvio.colors.textPrimary)}
   if(f.ownerManaged) row("managed",{stringResource(Res.string.sharing_managed_separately)},f.deviceOnly?.let {d->SharingStrings.device(d)}?.let {r-> val t:Txt={stringResource(r)}; t},false) {}
   else {
    item("field-controls") {
     val rules by SharingController.rules.collectAsState()
     val busy by SharingController.busy.collectAsState()
     val partsRevision by SyncParts.revision.collectAsState()
     SettingsGroup(isTablet) {
      SettingsNavigationRow(stringResource(Res.string.sharing_use_for)+": "+scopeValue(f,rules,active),stringResource(if(f.profiled) Res.string.sharing_use_for_note else Res.string.sharing_use_for_device_wide),isTablet=isTablet,enabled=f.profiled && !busy,onClick={s.picker="scope"})
      SettingsGroupDivider(isTablet)
      if(f.deviceOnly!=null) SettingsNavigationRow(stringResource(Res.string.sharing_kept_on_device),SharingStrings.device(f.deviceOnly!!)?.let {stringResource(it)},isTablet=isTablet,enabled=false,onClick={})
      else {
       val follows=remember(partsRevision,rules) {SharingMessages.partOf(f)?.takeIf {rules.syncChoice(f,active)==null}}
       val note=when {
        follows!=null->stringResource(Res.string.sharing_sync_follows_part,syncPartLabel(follows))
        f.performance->stringResource(Res.string.sharing_sync_performance_note)
        else->stringResource(Res.string.sharing_sync_note)
       }
       SettingsSwitchRow(stringResource(Res.string.sharing_sync_devices),note,remember(partsRevision,rules) {rules.canSync(f,active)},enabled=!busy,isTablet=isTablet) {on->s.run {SharingController.setSync(f,on)}}
      }
     }
    }
   }
  }
  s.part!=null -> {
   val p=s.part!!
   item("part-switch") {
    val partsRevision by SyncParts.revision.collectAsState()
    SettingsGroup(isTablet) {SettingsSwitchRow(stringResource(Res.string.sharing_part_whole),syncPartDescription(p),remember(partsRevision) {SyncParts.isOn(p)},enabled=!s.busy,isTablet=isTablet) {on->SyncParts.set(p,on);LiveTvCloudSync.partsChanged()}}
   }
   val rows=SharingCatalog.fields.filter {SharingMessages.partOf(it)==p && !it.ownerManaged && it.deviceOnly==null}
   items(rows,key={"part-${it.id}"}) {f->SettingsGroup(isTablet) {
    val currentRules by SharingController.rules.collectAsState()
    val partsRevision by SyncParts.revision.collectAsState()
    SettingsNavigationRow(label(f),section(f)+" · "+remember(partsRevision,currentRules) {currentRules.canSync(f,active)}.let {stringResource(if(it) Res.string.sharing_syncs else Res.string.sharing_no_sync)},isTablet=isTablet,onClick={s.field=f})
   }}
  }
  s.category!=null || s.search -> {
   item("search") {OutlinedTextField(s.query,{s.query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text(stringResource(Res.string.sharing_search))})}
   items(SharingCatalog.fields.filter {(s.category==null || it.category==s.category) && (!s.copy || it.canCopy)},key={it.id}) {f->
    val name=label(f);val sec=section(f)
    if(s.query.isBlank() || (name+" "+sec+" "+f.label).contains(s.query,true)) SettingsGroup(isTablet) {
     val currentRules by SharingController.rules.collectAsState()
     if(s.copy) SettingsSwitchRow(name,sec,f.id in s.selected,enabled=!s.busy,isTablet=isTablet) {on->s.selected=if(on) s.selected+f.id else s.selected-f.id}
     else SettingsNavigationRow(name,sec+" · "+if(f.ownerManaged) stringResource(Res.string.sharing_managed_separately) else if(f.deviceOnly!=null) stringResource(Res.string.sharing_device_only) else stringResource(Res.string.sharing_value_pair,scopeValue(f,currentRules,active),syncValue(f,currentRules,active)),isTablet=isTablet,onClick={s.field=f})
    }
   }
   if(s.copy) row("select-done",{stringResource(Res.string.sharing_done_selecting)},{stringResource(Res.string.sharing_selected_count,s.selected.size)}) {s.category=null;s.search=false;s.query=""}
  }
  else -> {
   if(s.copy) {
    row("source",{stringResource(Res.string.sharing_copy_from)},{s.profiles.firstOrNull {it.id==s.source}?.name ?: stringResource(Res.string.sharing_main_profile)},!s.busy) {s.picker="source"}
    row("targets",{stringResource(Res.string.sharing_copy_to)},{s.profiles.filter {it.id in s.targets}.joinToString {it.name}.ifEmpty {stringResource(Res.string.sharing_choose_profiles)}},!s.busy) {s.picker="targets"}
    row("review",{stringResource(Res.string.sharing_review_title)},{count(s.selected.size)},!s.busy && s.selected.isNotEmpty() && s.targets.isNotEmpty()) {
     s.run(mutates=false) {s.preview=SharingController.copier.preview(s.source,s.targets,s.selected.mapNotNull(SharingCatalog.byId::get),SharingPolicy.current)}
    }
   } else {
    item("intro") {Text(stringResource(Res.string.sharing_subtitle),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
    heading("profiles-heading") {stringResource(Res.string.sharing_group_profiles)}
    row("copy",{stringResource(Res.string.sharing_copy_title)},{stringResource(if(active==1) Res.string.sharing_copy_row_summary else Res.string.sharing_copy_main_only)},active==1 && !s.busy) {s.copy=true}
    row("find",{stringResource(Res.string.sharing_search)},{stringResource(Res.string.sharing_search_summary)}) {s.search=true}
    heading("sync-heading") {stringResource(Res.string.sharing_group_sync)}
    item("sync-parts") {
     val cloud by remember { LiveTvCloudSync.start(); LiveTvCloudSync.state }.collectAsState()
     val partsRevision by SyncParts.revision.collectAsState()
     SettingsGroup(isTablet) {
      if(!cloud.enabled) SettingsNavigationRow(stringResource(Res.string.sharing_group_sync_off),null,isTablet=isTablet,enabled=false,onClick={})
      else SyncPart.entries.forEachIndexed {index,p->
       if(index>0) SettingsGroupDivider(isTablet)
       val on=remember(partsRevision) {SyncParts.isOn(p)}
       SettingsNavigationRow(syncPartLabel(p),stringResource(if(on) Res.string.sharing_syncs else Res.string.sharing_no_sync)+" · "+stringResource(Res.string.sharing_part_open),isTablet=isTablet,enabled=!s.busy,onClick={s.part=p})
      }
     }
    }
    heading("settings-heading") {stringResource(Res.string.sharing_group_settings)}
   }
   val categories=SharingCategory.entries.filter {c->SharingCatalog.fields.any {it.category==c && (!s.copy || it.canCopy)}}
   item("categories") {SettingsGroup(isTablet) {
    categories.forEachIndexed {index,c->
     if(index>0) SettingsGroupDivider(isTablet)
     val n=SharingCatalog.fields.count {it.category==c && (!s.copy || it.id in s.selected)}
     SettingsNavigationRow(stringResource(SharingStrings.category(c)),if(s.copy) stringResource(Res.string.sharing_selected_count,n) else count(n),isTablet=isTablet,onClick={s.category=c})
    }
   }}
  }
 }
}
