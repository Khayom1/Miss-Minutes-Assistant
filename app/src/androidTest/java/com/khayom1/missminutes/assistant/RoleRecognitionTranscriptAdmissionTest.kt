package com.khayom1.missminutes.assistant

import android.os.Bundle
import android.speech.SpeechRecognizer
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Current-main RecognitionSession and actual role forwarding functions,
 * with inert local fake delegates/sinks. No Android recognizer, role or mic. */
@RunWith(AndroidJUnit4::class)
class RoleRecognitionTranscriptAdmissionTest {
    private class Handle { var releases=0 }
    private data class Access(val id:Long,val handle:Handle)
    private class H {
        val sessions=RecognitionSession<Handle>()
        val partials=mutableListOf<Pair<Access,Bundle>>()
        val finals=mutableListOf<Pair<Access,Bundle>>()
        val errors=mutableListOf<Access>()
        fun start():Access {
            sessions.cancel()?.let { it.releases++ }
            val handle=Handle()
            return Access(sessions.begin(handle),handle)
        }
        fun partial(a:Access,results:Bundle?) =
            forwardRolePartial(sessions,a.id,a.handle,results){partials.add(a to it)}
        fun final(a:Access,results:Bundle?) =
            forwardRoleFinal(sessions,a.id,a.handle,results,finish={deliver ->
                // Same exact current-main terminal gate and retirement order,
                // but simulated destroy rather than platform capture.
                if(sessions.finish(a.id,a.handle)) {
                    a.handle.releases++
                    runCatching(deliver)
                }
            },send={finals.add(a to it)},noMatch={errors.add(a)})
        fun current(a:Access)=sessions.isCurrent(a.id,a.handle)
    }

    @Suppress("UNCHECKED_CAST")
    private fun observation(values:List<Any?>)=Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,ArrayList(values) as ArrayList<String>)
        putString("synthetic_metadata","unchanged")
    }
    private fun malformedValues()=listOf(
        listOf("valid","\uD800"),listOf("\uDC00","valid"),
        listOf("valid",42),listOf("valid",null),
        List(33){"valid"},listOf("valid"," ".repeat(16_385))
    )
    private fun badPartial(b:Bundle?) {
        val h=H();val a=h.start();h.partial(a,b)
        assertTrue(h.partials.isEmpty());assertTrue(h.errors.isEmpty());assertTrue(h.finals.isEmpty())
        assertTrue(h.current(a));assertEquals(0,a.handle.releases)
        val good=observation(listOf("good","second"))
        h.partial(a,good);assertSame(good,h.partials.single().second)
        h.final(a,good);assertSame(good,h.finals.single().second);assertEquals(1,a.handle.releases)
    }
    private fun badFinal(b:Bundle?) {
        val h=H();val a=h.start();h.final(a,b)
        assertEquals(listOf(a),h.errors);assertTrue(h.finals.isEmpty());assertFalse(h.current(a));assertEquals(1,a.handle.releases)
        val good=observation(listOf("good"))
        h.final(a,good);h.partial(a,good);assertTrue(h.finals.isEmpty());assertTrue(h.partials.isEmpty());assertEquals(1,h.errors.size);assertEquals(1,a.handle.releases)
        val next=h.start();h.final(next,good);assertSame(next,h.finals.single().first);assertSame(good,h.finals.single().second);assertEquals(1,next.handle.releases)
    }
    @Test fun malformedSurrogatePartialIgnored() {
        badPartial(observation(malformedValues()[0]));badPartial(observation(malformedValues()[1]))
    }
    @Test fun wrongAndNullAlternativePartialIgnored() {
        badPartial(observation(malformedValues()[2]));badPartial(observation(malformedValues()[3]))
    }
    @Test fun oversizedAndExcessAlternativePartialIgnored() {
        badPartial(observation(malformedValues()[4]));badPartial(observation(malformedValues()[5]))
    }
    @Test fun emptyMissingAndWrongFieldPartialIgnored() {
        badPartial(null);badPartial(Bundle());badPartial(observation(emptyList()))
        badPartial(Bundle().apply { putString(SpeechRecognizer.RESULTS_RECOGNITION,"bad field") })
    }
    @Test fun malformedSurrogateFinalNoMatch() {
        badFinal(observation(malformedValues()[0]));badFinal(observation(malformedValues()[1]))
    }
    @Test fun wrongAndNullAlternativeFinalNoMatch() {
        badFinal(observation(malformedValues()[2]));badFinal(observation(malformedValues()[3]))
    }
    @Test fun oversizedAndExcessAlternativeFinalNoMatch() {
        badFinal(observation(malformedValues()[4]));badFinal(observation(malformedValues()[5]))
    }
    @Test fun emptyMissingAndWrongFieldFinalNoMatch() {
        badFinal(null);badFinal(Bundle());badFinal(observation(emptyList()))
        badFinal(Bundle().apply { putString(SpeechRecognizer.RESULTS_RECOGNITION,"bad field") })
    }
    @Test fun validBoundaryRankWhitespaceAndMetadataAreUnchanged() {
        val h=H();val a=h.start();val exact="😀".repeat(8192)
        val original=observation(listOf(exact,"  салом  ")+List(30){""})
        h.partial(a,original);assertSame(a,h.partials.single().first);assertSame(original,h.partials.single().second)
        h.final(a,original);assertSame(a,h.finals.single().first);assertSame(original,h.finals.single().second);assertEquals(1,a.handle.releases)
        val blank=h.start();val blankBundle=observation(listOf("  ",""))
        h.partial(blank,blankBundle);assertSame(blankBundle,h.partials.last().second)
        h.final(blank,blankBundle);assertSame(blankBundle,h.finals.last().second);assertEquals(1,blank.handle.releases);assertTrue(h.errors.isEmpty())
    }
    @Test fun replacedClientCannotPublishOrRetireSuccessor() {
        val h=H();val old=h.start();val current=h.start();val good=observation(listOf("current"))
        assertEquals(1,old.handle.releases);h.partial(old,good);h.final(old,null)
        assertTrue(h.partials.isEmpty());assertTrue(h.finals.isEmpty());assertTrue(h.errors.isEmpty());assertTrue(h.current(current))
        assertEquals(0,current.handle.releases)
        h.final(current,good);assertSame(current,h.finals.single().first);assertEquals(1,current.handle.releases)
    }
    /** Synthetic mutable ArrayList: no claim a platform Parcel invokes this fake. */
    private fun replaceDuringValidation(terminal:Boolean) {
        val h=H();val old=h.start();var replacement:Access?=null
        val list=object:ArrayList<String>(listOf("valid")) {
            override fun get(index:Int):String {
                if(replacement==null) replacement=h.start()
                return super.get(index)
            }
        }
        val supplied=Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,list) }
        if(terminal) h.final(old,supplied) else h.partial(old,supplied)
        val current=checkNotNull(replacement)
        assertFalse(h.current(old));assertTrue(h.current(current))
        assertTrue(h.partials.isEmpty());assertTrue(h.finals.isEmpty());assertTrue(h.errors.isEmpty())
        assertEquals(1,old.handle.releases);assertEquals(0,current.handle.releases)
        val valid=observation(listOf("new"))
        h.final(current,valid);assertSame(current,h.finals.single().first);assertSame(valid,h.finals.single().second);assertEquals(1,current.handle.releases)
    }
    @Test fun replacementDuringPartialValidationSuppressesOldHypothesis()=replaceDuringValidation(false)
    @Test fun replacementDuringFinalValidationDoesNotRetireSuccessor()=replaceDuringValidation(true)
}
