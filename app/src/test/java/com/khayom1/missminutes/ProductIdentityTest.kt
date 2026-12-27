package com.khayom1.missminutes

import org.junit.Assert.assertEquals
import org.junit.Test

class ProductIdentityTest {
    @Test
    fun productIdentityIsStable() {
        assertEquals("Miss Minutes", ProductIdentity.NAME)
        assertEquals("com.khayom1.missminutes", ProductIdentity.APPLICATION_ID)
        assertEquals("VEYROST", ProductIdentity.COMPANY_NAME)
        assertEquals("https://veyrost.com", ProductIdentity.COMPANY_URL)
        assertEquals(BuildConfig.VERSION_NAME, ProductIdentity.VERSION_NAME)
    }
}
