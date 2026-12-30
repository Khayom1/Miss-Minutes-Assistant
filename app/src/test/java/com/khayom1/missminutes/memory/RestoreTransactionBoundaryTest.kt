package com.khayom1.missminutes.memory

import org.junit.Assert.*
import org.junit.Test

class RestoreTransactionBoundaryTest {
    private class Fake {
        var active=false; var marked=false; var nestedFailed=false
        var token="original"; var pending="original"; var begins=0; var ends=0; var bodies=0
        var beginError=false; var markError=false; var endError=false; var bodyError=false
        var externalAfterEnd=false; var readErrorAfterEnd=false; var unchanged=false; var failBeforeWitness=false
        var failure:Exception=IllegalStateException("synthetic failure")
        fun run():RestoreTransactionOutcome<String> = RestoreTransactionBoundary.execute(
            inTransaction={active}, begin={begins++; if(beginError)throw failure;active=true},
            markSuccessful={marked=true;if(markError)throw failure}, end={
                ends++; if(marked&&!nestedFailed)token=pending;active=false
                if(externalAfterEnd)token="newer"
                if(endError)throw failure
            }, witness={if(active&&failBeforeWitness&&bodies==0 || !active&&readErrorAfterEnd)throw failure
                if(active)pending else token}, body={bodies++;if(!unchanged)pending="restore"
                if(bodyError)throw failure;"summary"})
    }
    @Test fun normalCommitRequiresExactObservedWitness() { val f=Fake();assertEquals(RestoreTransactionOutcome.Committed("summary"),f.run());assertEquals("restore",f.token);assertEquals(1,f.ends) }
    @Test fun unmarkedFailureWithNormalEndIsRollback() { val f=Fake();f.bodyError=true;assertEquals(RestoreTransactionOutcome.RolledBack(f.failure),f.run());assertEquals("original",f.token);assertEquals(1,f.ends) }
    @Test fun nestedAdmissionDoesNotTouchOuterTransaction() { val f=Fake();f.active=true;assertTrue(f.run() is RestoreTransactionOutcome.NotStarted);assertTrue(f.active);assertEquals(0,f.begins);assertEquals(0,f.ends);assertEquals(0,f.bodies) }
    @Test fun failedBeginIsUnknownAndNeverEndsAnUnacquiredTransaction() { val f=Fake();f.beginError=true;assertEquals(RestoreTransactionOutcome.Unknown(f.failure),f.run());assertEquals(0,f.ends);assertEquals(0,f.bodies) }
    @Test fun failedSuccessfulMarkIsUnknownEvenIfEffectCommitted() { val f=Fake();f.markError=true;assertEquals(RestoreTransactionOutcome.Unknown(f.failure),f.run());assertEquals("restore",f.token);assertEquals(1,f.ends) }
    @Test fun endErrorAfterMarkRemainsUnknown() { val f=Fake();f.endError=true;assertEquals(RestoreTransactionOutcome.Unknown(f.failure),f.run());assertEquals("restore",f.token);assertEquals(1,f.ends) }
    @Test fun endErrorAfterBodyErrorRemainsUnknown() { val f=Fake();f.bodyError=true;f.endError=true;assertEquals(RestoreTransactionOutcome.Unknown(f.failure),f.run());assertEquals("original",f.token);assertEquals(1,f.ends) }
    @Test fun silentNestedRollbackNeverClaimsCommit() { val f=Fake();f.nestedFailed=true;assertTrue(f.run() is RestoreTransactionOutcome.Unknown);assertEquals("original",f.token) }
    @Test fun replacedCommitWitnessIsNotRollbackOrConfirmedCommit() { val f=Fake();f.externalAfterEnd=true;assertTrue(f.run() is RestoreTransactionOutcome.Unknown);assertEquals("newer",f.token) }
    @Test fun unavailableReadbackIsUnknown() { val f=Fake();f.readErrorAfterEnd=true;assertEquals(RestoreTransactionOutcome.Unknown(f.failure),f.run());assertEquals("restore",f.token) }
    @Test fun unchangedWitnessRollsBackWithoutMark() { val f=Fake();f.unchanged=true;assertTrue(f.run() is RestoreTransactionOutcome.RolledBack);assertFalse(f.marked);assertEquals("original",f.token) }
    @Test fun witnessFailureBeforeBodyRollsBackWithoutAdmission() { val f=Fake();f.failBeforeWitness=true;assertEquals(RestoreTransactionOutcome.RolledBack(f.failure),f.run());assertEquals(0,f.bodies);assertFalse(f.marked) }
    @Test fun cancelledCauseIsRetainedInRollbackAndUnknown() {
        for (phase in listOf("body","mark","end")) {
            val f=Fake();val cancel=java.util.concurrent.CancellationException("cancelled");f.failure=cancel
            when(phase){"body"->f.bodyError=true;"mark"->f.markError=true;else->f.endError=true}
            val result=f.run()
            if(phase=="body")assertSame(cancel,(result as RestoreTransactionOutcome.RolledBack).cause)
            else assertSame(cancel,(result as RestoreTransactionOutcome.Unknown).cause)
            assertEquals(1,f.ends)
        }
    }
}
