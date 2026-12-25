package com.khayom1.missminutes.device
import com.khayom1.missminutes.plugins.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
private const val NOW=1700000000000L
private class FakeGateway(val mode:String):CalendarReminderGateway{
 val calls=mutableListOf<String>()
 override fun writableCalendars():List<WritableCalendar>{calls.add("calendars");return if(mode=="none")emptyList() else listOf(WritableCalendar(1,500,true,true,1,setOf(1)))}
 override fun insertEvent(calendarId:Long,title:String,description:String,startEpochMillis:Long,endEpochMillis:Long,timeZoneId:String):Long?{calls.add("event");check(calendarId==1L&&title=="Synthetic fixture"&&endEpochMillis-startEpochMillis==1800000L);return if(mode=="event-null")null else 42L}
 override fun insertReminder(eventId:Long,minutesBefore:Int,method:Int):Boolean{calls.add("reminder");check(eventId==42L&&minutesBefore==10&&method==1);return mode=="success"}
 override fun deleteEvent(eventId:Long):Boolean{calls.add("delete");check(eventId==42L);return mode=="cleanup"}
}
private data class Fixture(val g:FakeGateway,val da:MutableList<String>,val pa:MutableList<String>,val dispatcher:PluginToolCallDispatcher,val registry:PluginRegistry,val name:String)
private fun fixture(mode:String,consent:Boolean=true,access:PluginAccessDecision=PluginAccessDecision.Granted,deviceAllowed:Boolean=true,auditOK:Boolean=true):Fixture{
 val g=FakeGateway(mode);val host=AndroidDeviceToolHost(InstrumentationRegistry.getInstrumentation().targetContext,g)
 val da=mutableListOf<String>();val pa=mutableListOf<String>()
 val engine=DeviceToolEngine(DeviceToolAuthorization{deviceAllowed},host,DeviceToolAuditLog{da.add(it.outcome)},{NOW})
 val registry=PluginRegistry(AndroidDeviceStatusPlugin.handlers(engine),PluginConsentStore{consent},PluginAuditLog{if(!auditOK)throw IllegalStateException("synthetic");pa.add(it.outcome)},{NOW},accessChecker=PluginAccessChecker{_,_->access})
 check(registry.install(AndroidDeviceStatusPlugin.manifest()))
 val name=registry.toolCatalog().first{it.actionId=="create_reminder"}.toolName
 return Fixture(g,da,pa,PluginToolCallDispatcher(registry),registry,name)
}
private const val ARGS="""{"title":"Synthetic fixture","description":"","startEpochMillis":1700000060000}"""
private fun runCase(mode:String){
 val f=fixture(mode);val result=f.dispatcher.execute(f.name,ARGS,true)
 val want=mode=="success"
 val calls=when(mode){"none"->listOf("calendars");"event-null"->listOf("calendars","event");"success"->listOf("calendars","event","reminder");else->listOf("calendars","event","reminder","delete")}
 check(f.g.calls==calls)
 if(mode=="cleanup-failed")check(result.message.contains("could not be removed automatically"))
 check(result.success==want&&result.status==(if(want)PluginExecutionStatus.SUCCEEDED else PluginExecutionStatus.FAILED)&&f.da==listOf("requested",if(want)"success" else "failed")&&f.pa==listOf("requested",if(want)"success" else "failed")){"success="+result.success+" status="+result.status+" audit="+f.da+" plugin="+f.pa}
}
@RunWith(AndroidJUnit4::class)
class CalendarOutcomeAndroidTest {
 @Test fun noWritableCalendarIsFailed() = runCase("none")
 @Test fun nullEventIsFailed() = runCase("event-null")
 @Test fun reminderFailureWithCleanupIsFailed() = runCase("cleanup")
 @Test fun reminderFailureWithIncompleteCleanupIsFailed() = runCase("cleanup-failed")
 @Test fun syntheticReminderSuccessIsSucceeded() = runCase("success")
 @Test fun confirmationDeniedDoesNotTouchGateway() {
   val f=fixture("success");val r=f.dispatcher.execute(f.name,ARGS,false)
   check(!r.success&&r.status==PluginExecutionStatus.CONFIRMATION_REQUIRED&&f.g.calls.isEmpty()&&f.da.isEmpty())
 }
 @Test fun consentDeniedDoesNotTouchGateway() {
   val f=fixture("success",consent=false);val r=f.dispatcher.execute(f.name,ARGS,true)
   check(!r.success&&f.g.calls.isEmpty()&&f.da.isEmpty())
 }
 @Test fun accessDeniedDoesNotTouchGateway() {
   val f=fixture("success",access=PluginAccessDecision.PermissionRequired("fictional","fixture","fixture"));val r=f.dispatcher.execute(f.name,ARGS,true)
   check(!r.success&&r.status==PluginExecutionStatus.PERMISSION_REQUIRED&&f.g.calls.isEmpty()&&f.da.isEmpty())
 }
 @Test fun deviceAuthorizationDeniedDoesNotTouchGateway() {
   val f=fixture("success",deviceAllowed=false);val r=f.dispatcher.execute(f.name,ARGS,true)
   check(!r.success&&f.g.calls.isEmpty()&&f.da==listOf("denied"))
 }
 @Test fun pluginAuditDeniedDoesNotTouchGateway() {
   val f=fixture("success",auditOK=false);val r=f.dispatcher.execute(f.name,ARGS,true)
   check(!r.success&&r.status==PluginExecutionStatus.AUDIT_UNAVAILABLE&&f.g.calls.isEmpty())
 }
 @Test fun malformedArgumentsDoNotTouchGateway() {
   val f=fixture("success");val r=f.dispatcher.execute(f.name,"{}",true)
   check(!r.success&&r.status==PluginExecutionStatus.INVALID_ARGUMENTS&&f.g.calls.isEmpty())
 }
 @Test fun deviceInfoDoesNotTouchCalendarGateway() {
   val f=fixture("success");val name=f.registry.toolCatalog().first{it.actionId=="device_info"}.toolName;val r=f.dispatcher.execute(name,"{}",false)
   check(r.success&&r.message.isNotBlank()&&f.g.calls.isEmpty())
 }
}
