package com.nextbench.app.marketplace

import com.nextbench.data.model.Product
import com.nextbench.data.model.ProductStatus
import com.nextbench.data.model.UserData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductDetailViewModelTest {

    @Test
    fun `new buyers can act on an available listing without school verification`() {
        val product = Product(id = "p", sellerId = "seller", status = ProductStatus.Available.raw)
        val buyer = UserData(uid = "buyer", school = "", verified = false)
        val policy = productActionPolicy(product, buyer)

        assertTrue(policy.canReserve)
        assertTrue(policy.canContactSeller)
        assertTrue(policy.canWishlist)
        assertFalse(policy.canEdit)
        assertEquals(policy, productActionPolicy(product, buyer.copy(verified = true)))
    }

    @Test
    fun `a missing or blank account grants no actions`() {
        val product = Product(id = "p", sellerId = "seller", status = ProductStatus.Available.raw)

        assertEquals(ProductActionPolicy(), productActionPolicy(product, null))
        assertEquals(ProductActionPolicy(), productActionPolicy(product, UserData(uid = " ", verified = true)))
        assertEquals(ProductActionPolicy(), productActionPolicy(product.copy(sellerId = ""), UserData(uid = "buyer")))
        assertFalse(product.canInteractAsBuyer(null))
        assertFalse(product.canInteractAsBuyer(" "))
        assertFalse(product.canInteractAsBuyer("seller"))
    }

    @Test
    fun `other buyers cannot cancel an existing reservation or claim a sale`() {
        val product = Product(id = "p", sellerId = "seller", status = ProductStatus.Reserved.raw, reservedById = "buyer")
        val buyer = productActionPolicy(product, UserData(uid = "buyer"))
        val other = productActionPolicy(product, UserData(uid = "other"))

        assertTrue(buyer.canCancelReservation)
        assertFalse(buyer.canMarkSold)
        assertFalse(other.canCancelReservation)
        assertFalse(other.canMarkSold)
        assertFalse(other.canReserve)
    }

    @Test
    fun `seller controls follow firestore status transitions`() {
        val seller = UserData(uid = "seller")
        val available = productActionPolicy(
            Product(id = "p", sellerId = "seller", status = ProductStatus.Available.raw),
            seller,
        )
        val reserved = productActionPolicy(
            Product(id = "p", sellerId = "seller", status = ProductStatus.Reserved.raw, reservedById = "buyer"),
            seller,
        )

        assertTrue(available.canEdit)
        assertFalse(available.canMarkSold)
        assertFalse(available.canReserve)
        assertFalse(available.canContactSeller)
        assertFalse(available.canWishlist)
        assertTrue(reserved.canMarkSold)
        assertTrue(reserved.canCancelReservation)
        assertFalse(reserved.canEdit)
    }

    @Test
    fun `only the completed buyer can review a sold listing`() {
        val product = Product(
            id = "p",
            sellerId = "seller",
            reservedById = "buyer",
            status = ProductStatus.Sold.raw,
        )

        assertTrue(productActionPolicy(product, UserData(uid = "buyer")).canReview)
        assertFalse(productActionPolicy(product, UserData(uid = "other")).canReview)
        assertFalse(productActionPolicy(product, UserData(uid = "seller")).canReview)
    }

    @Test
    fun `pending and rejected listings never expose buyer interactions`() {
        listOf(ProductStatus.Pending, ProductStatus.Rejected).forEach { status ->
            val policy = productActionPolicy(
                Product(id = "p", sellerId = "seller", status = status.raw),
                UserData(uid = "buyer"),
            )

            assertFalse(policy.canReserve)
            assertFalse(policy.canContactSeller)
            assertFalse(policy.canWishlist)
        }
    }

    @Test
    fun `detail errors retain useful validation feedback`() {
        assertTrue(IllegalStateException("Firebase is not configured").productDetailMessage().contains("google-services.json"))
        assertTrue(IllegalArgumentException("Reviews can be up to 500 characters.").productDetailMessage().contains("500"))
    }
}
