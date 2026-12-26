package com.khayom1.missminutes.ui

import androidx.lifecycle.ViewModel

/** Activity-retained in-memory data only. This is not process-death persistence. */
class InactiveComposerDraftRetainer : ViewModel() {
    private val vault = InactiveComposerDraftVault()

    internal fun newSession(): InactiveComposerDraftVault.Session = vault.newSession()

    override fun onCleared() {
        vault.close()
        super.onCleared()
    }
}
