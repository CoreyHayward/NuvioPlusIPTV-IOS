package com.nuvio.app.features.sharing
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class SettingsSharingTest {
 @AfterTest fun resetPolicy() {install();SharingPolicy.legacyChoice={null};SharingTransfer.profileSlot={null}}
 private val portable=SharingField("test","language","Language",SharingCategory.APPEARANCE,"Theme",true)
 private val heavy=portable.copy(key="buffer",performance=true)
 private fun raw(v:String)=SharingValue.encode(v)
 private fun install(rules:SharingRules=SharingRules()) {SharingPolicy.install(rules.encode()) {true}}
 @Test fun portableAndPerformanceDefaultsDiffer() {assertTrue(SharingRules().canSync(portable,1));assertFalse(SharingRules().canSync(heavy,1))}
 @Test fun performanceMayBeExplicitlyShared() {assertTrue(SharingRules().withSync(heavy,2,true).canSync(heavy,2))}
 @Test fun credentialsCannotBeCopiedOrShared() {val f=portable.copy(deviceOnly="Account authorization",ownerManaged=true);assertFalse(f.canCopy);assertFalse(SharingRules().canSync(f,1))}
 @Test fun profileScopeDoesNotEnableDeviceSync() {val r=SharingRules().withScope(portable,2,SharingScope.ALL_PROFILES).withSync(portable,2,false);assertEquals(SharingScope.ALL_PROFILES,r.scope(portable,3));assertFalse(r.canSync(portable,3))}
 @Test fun receivingOneMembershipKeepsOtherOverrides() {val r=SharingRules().withScope(portable,3,SharingScope.THIS_PROFILE).join(portable,2);assertEquals(SharingScope.THIS_PROFILE,r.scope(portable,3));assertEquals(SharingScope.ALL_PROFILES,r.scope(portable,2))}
 @Test fun deletedProfileLosesItsOwnPolicy() {val r=SharingRules().manage(portable,2).withScope(portable,2,SharingScope.THIS_PROFILE).withSync(portable,2,false).withoutProfile(2);assertFalse(r.isManaged(portable,2));assertNull(r.syncChoice(portable,2))}
 @Test fun policyContainsChoicesAndNoValues() {val r=SharingRules().withSync(heavy,2,true).manage(heavy,2);val decoded=SharingRules.decode(r.encode());assertTrue(decoded.canSync(heavy,2));assertTrue(decoded.isManaged(heavy,2));assertFalse(r.encode().contains("Language"))}
 @Test fun invalidPolicyDoesNotInventChoices() {assertEquals(SharingRules(),SharingRules.decode("broken"));assertEquals(SharingRules(),SharingRules.decode(buildJsonObject {put("version",99)}.toString()))}
 @Test fun nestedCopyPreservesSiblingsAndUnknownKeys() {
  val f=portable.copy(path=listOf("audio","language"))
  val original=raw(buildJsonObject {put("audio",buildJsonObject {put("language","fr");put("volume",5)});put("future",true)}.toString())
  val patch=buildJsonObject {put("t","json");put("v","en")}
  val out=SharingSnapshot.patch(original,listOf(f),mapOf(f.id to patch))!!
  val doc=Json.parseToJsonElement(out.jsonObject.getValue("v").jsonPrimitive.content).jsonObject
  assertEquals(JsonPrimitive(5),doc.getValue("audio").jsonObject["volume"]);assertEquals(JsonPrimitive(true),doc["future"]);assertEquals(JsonPrimitive("en"),doc.getValue("audio").jsonObject["language"])
 }
 @Test fun nestedResetOnlyRemovesTheSelectedLeaf() {val f=portable.copy(path=listOf("one"));val original=raw(buildJsonObject {put("one",1);put("two",2)}.toString());val out=SharingSnapshot.patch(original,listOf(f),emptyMap())!!;assertEquals(buildJsonObject {put("two",2)}.toString(),out.jsonObject.getValue("v").jsonPrimitive.content)}
 @Test fun rawValueTypesAreValidated() {assertFalse(SharingSnapshot.valid(buildJsonObject {put("t","f");put("v","NaN")}));assertFalse(SharingSnapshot.valid(buildJsonObject {put("t","unknown");put("v",1)}))}
 @Test fun defaultOffLiveChoiceIsStrippedAndKeptLocally() {install();val f=SharingCatalog.fields.first {it.owner=="live" && it.performance && it.path.isEmpty() && it.deviceOnly==null};val incoming=JsonObject(mapOf(f.key to raw("remote")));val local=JsonObject(mapOf(f.key to raw("local")));assertFalse(f.key in SharingTransfer.live(incoming,strip=true));assertEquals(local[f.key],SharingTransfer.live(incoming,local)[f.key])}
 @Test fun explicitChoiceOverridesCoarseCategoryOff() {val f=SharingCatalog.fields.first {it.owner=="live" && it.path.isEmpty() && it.deviceOnly==null};install(SharingRules().withSync(f,1,true));val incoming=JsonObject(mapOf(f.key to raw("chosen")));assertEquals(incoming[f.key],SharingTransfer.live(incoming,legacy={false},strip=true)[f.key])}
 @Test fun liveRoutingWritesOnlyThePersonalSlot() {val f=SharingCatalog.fields.first {it.owner=="live" && it.defaultAllProfiles && it.profiled && it.path.isEmpty() && it.deviceOnly==null};install(SharingRules().withScope(f,2,SharingScope.THIS_PROFILE));val original=mapOf(f.key to raw("main"),SharingLiveRouting.own(f.key,2) to raw("other"));val visible=SharingLiveMap.project(original,2);assertEquals(raw("other"),visible[f.key]);val routed=SharingLiveMap.route(original,visible,visible+(f.key to raw("edited")),2);assertEquals(raw("main"),routed[f.key]);assertEquals(raw("edited"),routed[SharingLiveRouting.own(f.key,2)])}
 @Test fun catalogueHasNoDuplicateFieldsOrMixedRootAndLeaves() {assertEquals(SharingCatalog.fields.size,SharingCatalog.byId.size);for(group in SharingCatalog.fields.groupBy {it.owner to it.key}.values) assertFalse(group.any {it.path.isEmpty()} && group.any {it.path.isNotEmpty()})}
 @Test fun sensitiveOwnersCannotEnterTheBridge() {assertFalse(SharingField("live","playlists","Playlists",SharingCategory.SERVICES,"",false).canBridge)}
 private class Values:SharingValues {
  var account="one";var ids=listOf(SharingProfile(1,"Main"),SharingProfile(2,"Other"));var writes=0;var failAt:Int?=null
  val data=mutableMapOf<Int,Map<String,JsonElement>>()
  override suspend fun profiles()=ids
  override fun accountIdentity()=account
  override suspend fun read(profile:Int,fields:List<SharingField>)=data[profile].orEmpty().filterKeys {k->fields.any {it.id==k}}
  override suspend fun write(profile:Int,fields:List<SharingField>,values:Map<String,JsonElement>,guard:()->Unit) {guard();writes++;val out=data[profile].orEmpty().toMutableMap();for(f in fields) if(f.id in values) out[f.id]=values.getValue(f.id) else out.remove(f.id);data[profile]=out;if(writes==failAt) {failAt=null;error("Synthetic write failure")}}
  override suspend fun refresh(profile:Int) {}
 }
 @Test fun copyingIsSelectiveAndIndependent()=runTest {val v=Values();v.data[1]=mapOf(portable.id to raw("en"));v.data[2]=mapOf(portable.id to raw("fr"),"history" to raw("keep"));val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());var rules=SharingRules();c.apply(p,rules) {rules=it};assertEquals(raw("en"),v.data[2]?.get(portable.id));assertEquals(raw("keep"),v.data[2]?.get("history"));assertEquals(SharingScope.THIS_PROFILE,rules.scope(portable,2))}
 @Test fun copyRefusesChangedAccount()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());v.account="two";assertFailsWith<IllegalStateException> {c.apply(p,SharingRules()) {}};assertEquals(0,v.writes)}
 @Test fun copyRefusesRemovedProfile()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());v.ids=v.ids.take(1);assertFailsWith<IllegalStateException> {c.apply(p,SharingRules()) {}};assertEquals(0,v.writes)}
 @Test fun copyRefusesChangedSource()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());v.data[1]=mapOf(portable.id to raw("new"));assertFailsWith<IllegalStateException> {c.apply(p,SharingRules()) {}};assertEquals(0,v.writes)}
 @Test fun copyRefusesChangedDestination()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());v.data[2]=mapOf(portable.id to raw("new"));assertFailsWith<IllegalStateException> {c.apply(p,SharingRules()) {}};assertEquals(0,v.writes)}
 @Test fun copyRefusesChangedSharingPolicy()=runTest {val v=Values();val c=SharingCopy(v);val p=c.preview(1,setOf(2),listOf(portable),SharingRules());assertFailsWith<IllegalStateException> {c.apply(p,SharingRules(revision=1)) {}};assertEquals(0,v.writes)}

 @Test fun sharedSyncFlagSurvivesTheMainProfileLeaving() {
  val r=SharingRules().withScope(portable,1,SharingScope.ALL_PROFILES).withSync(portable,1,true).withScope(portable,1,SharingScope.THIS_PROFILE).withSync(portable,1,false)
  assertFalse(r.canSync(portable,1));assertTrue(r.canSyncShared(portable));assertTrue(r.canSync(portable,2))
 }
 @Test fun explicitLegacyChoicesArePreservedWithoutChangingNewDefaults() {
  install();SharingPolicy.legacyChoice={false}
  assertFalse(SharingRules().canSync(portable,1));assertTrue(SharingRules().withSync(portable,1,true).canSync(portable,1))
 }
 @Test fun policyIsIsolatedByAccount() {
  install();var account="a";val saved=mutableMapOf<String,String>()
  SharingPolicy.bindAccount({account},{saved[it]},{id,text->saved[id]=text;true})
  SharingPolicy.saveNow(SharingRules().withSync(portable,1,false))
  account="b";assertTrue(SharingPolicy.current.canSync(portable,1))
  account="a";assertFalse(SharingPolicy.current.canSync(portable,1))
 }
 @Test fun deliberateBackupPreservesDeviceSyncSwitches() {
  install(SharingRules().withSync(heavy,1,true))
  val snapshot=SharingBackup.encode(JsonObject(mapOf("synthetic" to raw("value"))))
  val restored=SharingBackup.decode(JsonObject(mapOf(SharingBackup.KEY to snapshot)))!!
  assertTrue(restored.first.canSync(heavy,1));assertEquals(raw("value"),restored.second["synthetic"])
 }
 @Test fun legacyMatchedCopyPreservesIndependentlyScopedFields() {
  val f=SharingCatalog.fields.first {it.coreFeature!=null && it.path.isEmpty() && it.canCopy}
  install(SharingRules().withScope(f,1,SharingScope.THIS_PROFILE))
  val source=buildJsonObject {put(f.coreFeature!!,buildJsonObject {put(f.key,"source")})}
  val target=buildJsonObject {put(f.coreFeature!!,buildJsonObject {put(f.key,"target")})}
  assertEquals(target,SharingTransfer.core(source,target,2,sourceProfile=1,respectDeviceSync=false))
 }
 @Test fun legacyMatchedCopyStillWorksWhenOnlyDeviceSyncIsOff() {
  val f=SharingCatalog.fields.first {it.coreFeature!=null && it.path.isEmpty() && it.canCopy}
  install(SharingRules().withSync(f,2,false))
  val source=buildJsonObject {put(f.coreFeature!!,buildJsonObject {put(f.key,"source")})}
  val target=buildJsonObject {put(f.coreFeature!!,buildJsonObject {put(f.key,"target")})}
  assertEquals(source,SharingTransfer.core(source,target,2,sourceProfile=1,respectDeviceSync=false))
 }
 @Test fun partialCopyFailureRestoresOnlyItsWritesAndPolicy()=runTest {
  val v=Values();v.data[1]=mapOf(portable.id to raw("source"));v.data[2]=mapOf(portable.id to raw("target"),"history" to raw("keep"))
  val c=SharingCopy(v);val preview=c.preview(1,setOf(2),listOf(portable),SharingRules());var rules=SharingRules();v.failAt=1
  assertFailsWith<IllegalStateException> {c.apply(preview,rules) {rules=it}}
  assertEquals(raw("target"),v.data[2]?.get(portable.id));assertEquals(raw("keep"),v.data[2]?.get("history"));assertEquals(SharingRules(),rules)
 }

 @Test fun sharedWireIsIndependentOfTheDetachedMainProfile() {
  val f=SharingCatalog.fields.first {it.profiled && it.canBridge && it.valueType=="str" && !it.performance}
  install(SharingRules().withScope(f,1,SharingScope.ALL_PROFILES).withScope(f,1,SharingScope.THIS_PROFILE).withSync(f,1,false).withSync(f,2,true))
  assertEquals(SharingTransfer.wire(f,2),SharingTransfer.wire(f,3));assertNotEquals(SharingTransfer.wire(f,1),SharingTransfer.wire(f,2))
  val incoming=SharingTransfer.incoming(SharingTransfer.wire(f,2),SharingTransfer.entry(f,2,raw("value")))!!
  assertTrue(incoming.shared);assertEquals(SharingScope.ALL_PROFILES,incoming.scope)
 }
 @Test fun parentalAuthorizationRemainsWithItsExistingSecureOwner() {
  install();val f=SharingCatalog.fields.first {it.owner=="live" && it.key=="parental_pin"}
  assertFalse(f.canCopy);assertFalse(f.canBridge)
  val data=JsonObject(mapOf(f.key to raw("synthetic")))
  assertEquals(data,SharingTransfer.live(data,strip=true))
 }

 @Test fun legacyUuidJsonAliasesRespectEachIndividualSwitch() {
  install();val group=SharingCatalog.byOwner.getValue("native:nuvio_meta_screen_settings").filter {it.path.isNotEmpty()}
  val blocked=group.first();val other=group.first {it!=blocked}
  install(SharingRules().withSync(blocked,2,false).withSync(other,2,true));SharingTransfer.profileSlot={if(it=="synthetic-profile") 2 else null}
  val local=raw(SharingJson.patch(JsonObject(emptyMap()),blocked.path,JsonPrimitive("local")).toString())
  val remote=raw(SharingJson.patch(SharingJson.patch(JsonObject(emptyMap()),blocked.path,JsonPrimitive("remote")),other.path,JsonPrimitive("other")).toString())
  val out=SharingTransfer.nativeAlias("mobile_setting_v1_${blocked.key}_profile_synthetic-profile",remote,local)!!
  assertEquals(SharingSnapshot.read(local,blocked),SharingSnapshot.read(out,blocked));assertEquals(SharingSnapshot.read(remote,other),SharingSnapshot.read(out,other))
 }

 @Test fun credentialsInTheActualCatalogueStayWithTheirOwners() {
  for(f in SharingCatalog.fields.filter {it.ownerManaged}) {assertFalse(f.canCopy,f.id);assertFalse(f.canBridge,f.id);assertFalse(SharingRules().canSync(f,1),f.id)}
 }
 @Test fun deviceBoundChoicesMayBeCopiedOnThisDeviceButNeverSynced() {
  val f=portable.copy(deviceOnly="Choose a folder or app on this device.")
  assertTrue(f.canCopy);assertFalse(f.canBridge);assertFalse(SharingRules().canSync(f,1))
 }
 @Test fun deviceWideFlagsHaveOneChoiceAcrossProfiles() {
  val f=portable.copy(profiled=false)
  val r=SharingRules().withSync(f,3,false).manage(f,3)
  assertFalse(r.canSync(f,1));assertFalse(r.canSync(f,2));assertTrue(r.isManaged(f,1))
 }

 @Test fun creatingSharedDefaultsKeepsOtherProfilesIndependent() {
  val r=SharingRules().withScope(portable,3,SharingScope.THIS_PROFILE).withScope(portable,1,SharingScope.ALL_PROFILES)
  assertEquals(SharingScope.THIS_PROFILE,r.scope(portable,3));assertEquals(SharingScope.ALL_PROFILES,r.scope(portable,2))
 }
 @Test fun aNewScopeKeepsTheExistingDeviceSyncOptOut() {
  val own=SharingRules().withSync(portable,2,false).withScope(portable,2,SharingScope.ALL_PROFILES)
  assertFalse(own.canSync(portable,2))
  val shared=SharingRules().withScope(portable,1,SharingScope.ALL_PROFILES).withSync(portable,1,false).withScope(portable,1,SharingScope.THIS_PROFILE)
  assertFalse(shared.canSync(portable,1))
 }
 @Test fun incomingDefaultsIdentifyExistingPrivateDeviceChoicesBeforeMovingStorage() {
  val r=SharingRules().withSync(portable,2,false).manage(portable,2)
  assertEquals(listOf(2),r.privateSyncOverrides(portable,setOf(1,2,3)))
  assertTrue(r.withScope(portable,2,SharingScope.THIS_PROFILE).privateSyncOverrides(portable,setOf(1,2,3)).isEmpty())
 }

 /** One phone or tablet: its sharing choices and stored values. The account keeps one value per setting. */
 private class Phone(var rules:SharingRules=SharingRules(),val values:MutableMap<String,JsonElement> = mutableMapOf())
 private var account=buildJsonObject {}
 private val shadow=SharingCatalog.byId.getValue("native:nuvio_player_settings/decoder_priority")
 private val silence=SharingCatalog.fields.first {it.coreFeature=="player_settings" && it.nuvioSynced && it.defaultSync}
 private fun value(f:SharingField)=(account[f.coreFeature!!] as? JsonObject)?.get(f.key)
 private fun Phone.view(fields:Array<out SharingField>)=JsonObject(fields.groupBy {it.coreFeature!!}.mapValues {(_,all)->JsonObject(all.mapNotNull {f->values[f.key]?.let {f.key to it}}.toMap())})
 private fun Phone.push(vararg fields:SharingField) {install(rules);account=SharingTransfer.core(view(fields),account,1,preserveUnknown=true)}
 /** The same steps as ProfileSettingsSync.pull: keep what must be kept, take the rest, send if something was kept. */
 private fun Phone.pull(vararg fields:SharingField) {
  install(rules)
  val waiting=rules.waiting(1);val keep=SharingTransfer.keepOnce(1)
  val merged=SharingTransfer.core(account,view(fields),1,keep=keep)
  for(f in fields) (merged[f.coreFeature!!] as? JsonObject)?.get(f.key)?.let {values[f.key]=it} ?: values.remove(f.key)
  if(keep.isNotEmpty()) push(*fields)
  SharingTransfer.handedBack(1,waiting)
  rules=SharingPolicy.current
 }
 private fun hears(from:Phone,to:Phone) {to.rules=AccountSwitches.receive(to.rules,AccountSwitches.read(AccountSwitches.encode(from.rules)))}

 @Test fun aSettingNuviosAccountCarriesStaysWithItAfterApplyingItToAProfile() {
  val applied=SharingRules().withSync(silence,1,true).manage(silence,1)
  assertTrue(applied.handledByNuvio(silence,1));install(applied)
  assertEquals(raw("mine"),SharingTransfer.core(JsonObject(mapOf("player_settings" to JsonObject(mapOf(silence.key to raw("mine"))))),buildJsonObject {},1,true).getValue("player_settings").jsonObject[silence.key])
  assertFalse(SharingRules().withScope(silence,1,SharingScope.ALL_PROFILES).handledByNuvio(silence,1))
  // Not part of Nuvio's own sync: ours keeps carrying these.
  for(key in listOf("vod_cache_enabled","use_legacy_player_layout")) assertFalse(SharingCatalog.byId.getValue("native:nuvio_player_settings/"+key).nuvioSynced)
  assertFalse(SharingCatalog.byId.getValue("native:torrent_settings/p2p_enabled").nuvioSynced)
 }

 @Test fun whatDependsOnThePhoneStaysOnItUntilItIsShared() {
  assertFalse(SharingRules().canSync(shadow,1));assertFalse(SharingRules().manage(shadow,1).heldBefore(shadow,1))
  assertTrue(SharingRules().withSync(shadow,1,true).manage(shadow,1).heldBefore(shadow,1))
  assertFalse(SharingRules().withSync(shadow,1,true).manage(shadow,1).handBack(1).heldBefore(shadow,1))
 }

 @Test fun oneSettingInsideASavedGroupIsKeptWithoutItsNeighbours() {
  val group=SharingCatalog.fields.filter {it.coreFeature=="poster_card_style_settings_payload"}
  val mine=group[0];val other=group[1]
  fun payload(a:String,b:String)=buildJsonObject {put(mine.coreFeature!!,buildJsonObject {put(mine.path.single(),a);put(other.path.single(),b)}.toString())}
  fun read(data:JsonObject,f:SharingField)=Json.parseToJsonElement(data.getValue(f.coreFeature!!).jsonPrimitive.content).jsonObject[f.path.single()]?.jsonPrimitive?.content
  install(AccountSwitches.choose(SharingRules().handBack(1),mine,1,true))
  val pulled=SharingTransfer.core(payload("old","account"),payload("mine","local"),1,keep=SharingTransfer.keepOnce(1))
  assertEquals("mine",read(pulled,mine));assertEquals("account",read(pulled,other))
  install(SharingRules().handBack(1).withSync(mine,1,true).manage(mine,1).fetchingFor(mine,1))
  val pushed=SharingTransfer.core(payload("stale","local"),payload("account","account"),1,preserveUnknown=true)
  assertEquals("account",read(pushed,mine));assertEquals("local",read(pushed,other))
 }

 @Test fun theDeviceThatSharesASettingWinsOverAnothersOldValue() {
  val a=Phone(SharingRules().handBack(1),mutableMapOf(shadow.key to raw("A")));val b=Phone(SharingRules().handBack(1),mutableMapOf(shadow.key to raw("B")))
  a.rules=AccountSwitches.choose(a.rules,shadow,1,true)
  a.pull(shadow)
  assertEquals(raw("A"),value(shadow))
  hears(a,b)
  // B saves something else before it has fetched the setting, and its choice is confirmed meanwhile.
  b.rules=AccountSwitches.acknowledge(b.rules,AccountSwitches.read(AccountSwitches.encode(a.rules)))
  b.push(shadow)
  assertEquals(raw("A"),value(shadow))
  b.pull(shadow)
  assertEquals(raw("A"),b.values[shadow.key]);assertTrue(b.rules.waiting(1).isEmpty())
  // From here on either TV can change it.
  b.values[shadow.key]=raw("new");b.push(shadow);a.pull(shadow)
  assertEquals(raw("new"),a.values[shadow.key])
 }

 @Test fun aDeviceThatMissedTheOffDoesNotSendItsOldValue() {
  for(updated in listOf(true,false)) {
   account=buildJsonObject {}
   val start=if(updated) SharingRules() else SharingRules().handBack(1)
   val a=Phone(SharingRules().handBack(1),mutableMapOf(silence.key to raw("A")));val b=Phone(start,mutableMapOf(silence.key to raw("B")))
   a.rules=AccountSwitches.choose(AccountSwitches.choose(a.rules,silence,1,false),silence,1,true)
   // Not announced before the value is there to fetch.
   hears(a,b);assertTrue(b.rules.waiting(1).isEmpty())
   a.pull(silence);hears(a,b)
   b.push(silence);assertEquals(raw("A"),value(silence))
   b.pull(silence);assertEquals(raw("A"),b.values[silence.key]);assertEquals(raw("A"),value(silence))
  }
 }

 @Test fun whoASettingIsForFollowsOnTheOtherDeviceBothWays() {
  for(field in listOf(silence,shadow)) {
   account=buildJsonObject {}
   val shared=SharingRules().handBack(1).withSync(field,1,true).withScope(field,1,SharingScope.ALL_PROFILES).manage(field,1)
   val a=Phone(shared,mutableMapOf(field.key to raw("same")));val b=Phone(shared,mutableMapOf(field.key to raw("same")))
   a.rules=AccountSwitches.chooseScope(a.rules,field,1,SharingScope.THIS_PROFILE);a.values[field.key]=raw("A")
   a.pull(field);hears(a,b);b.pull(field)
   assertEquals(SharingScope.THIS_PROFILE,b.rules.scope(field,1));assertEquals(raw("A"),b.values[field.key])
   assertTrue(b.rules.waiting(1).isEmpty());assertEquals(SharingScope.ALL_PROFILES,b.rules.scope(field,2))
   a.rules=AccountSwitches.chooseScope(a.rules,field,1,SharingScope.ALL_PROFILES);hears(a,b)
   assertEquals(SharingScope.ALL_PROFILES,b.rules.scope(field,1))
  }
 }

 @Test fun aDeviceThatKeepsASettingAlsoKeepsWhoItIsFor() {
  val a=AccountSwitches.chooseScope(SharingRules().withScope(silence,1,SharingScope.ALL_PROFILES),silence,1,SharingScope.THIS_PROFILE).copy(toSend=emptySet())
  val b=SharingRules().withScope(silence,1,SharingScope.ALL_PROFILES).withSync(silence,1,false)
  val heard=AccountSwitches.receive(b,AccountSwitches.read(AccountSwitches.encode(a)))
  assertEquals(SharingScope.ALL_PROFILES,heard.scope(silence,1));assertFalse(heard.canSync(silence,1))
 }

 @Test fun sharingAnUnchangedSettingDoesNotBringBackAnOldValue() {
  account=buildJsonObject {put("player_settings",buildJsonObject {put(shadow.key,raw("old"))})}
  val a=Phone(SharingRules().handBack(1))
  a.rules=AccountSwitches.choose(a.rules,shadow,1,true)
  a.pull(shadow)
  assertNull(a.values[shadow.key]);assertNull(value(shadow))
 }

 @Test fun aValueChangedWhileForAllProfilesOrOffStays() {
  account=buildJsonObject {put("player_settings",buildJsonObject {put(silence.key,raw("before"))})}
  val a=Phone(SharingRules().handBack(1),mutableMapOf(silence.key to raw("before")))
  a.rules=a.rules.withScope(silence,1,SharingScope.ALL_PROFILES).manage(silence,1)
  a.values[silence.key]=raw("after");a.push(silence)
  assertEquals(raw("before"),value(silence))
  a.rules=a.rules.withScope(silence,1,SharingScope.THIS_PROFILE).manage(silence,1)
  a.pull(silence)
  assertEquals(raw("after"),a.values[silence.key]);assertEquals(raw("after"),value(silence))
  a.rules=AccountSwitches.choose(a.rules,silence,1,false)
  a.values[silence.key]=raw("mine");a.push(silence);a.pull(silence)
  assertEquals(raw("mine"),a.values[silence.key]);assertEquals(raw("after"),value(silence))
  a.rules=AccountSwitches.choose(a.rules,silence,1,true);a.pull(silence)
  assertEquals(raw("mine"),value(silence))
 }

 @Test fun whatIsStillToBeExchangedIsRememberedPerProfile() {
  val r=AccountSwitches.choose(SharingRules(),shadow,2,true)
  assertEquals(setOf(shadow.id+"@2"),SharingRules.decode(r.encode()).toSend)
  assertTrue(r.waiting(1).isEmpty());assertTrue(r.withoutProfile(2).waiting(2).isEmpty())
  assertTrue(AccountSwitches.choose(r,shadow,2,false).waiting(2).isEmpty())
 }
}
