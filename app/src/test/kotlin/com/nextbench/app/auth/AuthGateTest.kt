package com.nextbench.app.auth

import com.nextbench.app.navigation.NbRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class AuthGateTest {

    @Test
    fun studentActionsRequireSignInOnly() {
        assertEquals(RouteRequirement.Public, requirementForRoute(NbRoute.Feed.path))
        assertEquals(RouteRequirement.Public, requirementForRoute(NbRoute.Marketplace.path))
        assertEquals(RouteRequirement.Public, requirementForRoute(NbRoute.Search.path))
        assertEquals(RouteRequirement.SignedIn, requirementForRoute(NbRoute.ProductDetail.path))
        assertEquals(RouteRequirement.SignedIn, requirementForRoute(NbRoute.Profile.path))
        assertEquals(RouteRequirement.SignedIn, requirementForRoute(NbRoute.Create.path))
        assertEquals(RouteRequirement.SignedIn, requirementForRoute(NbRoute.EditItem.path))
        assertEquals(RouteRequirement.SignedIn, requirementForRoute(NbRoute.MessagesRoom.path))
        assertEquals(RouteRequirement.SignedIn, requirementForRoute(NbRoute.Share.path))
    }

    @Test
    fun signedOutUsersAreRedirectedOnlyFromProtectedRoutes() {
        assertEquals(
            GateDecision.Allow,
            gateDecision(RouteRequirement.Public, GateSession.SignedOut),
        )
        assertEquals(
            GateDecision.Redirect(NbRoute.Login.path),
            gateDecision(RouteRequirement.SignedIn, GateSession.SignedOut),
        )
    }

    @Test
    fun studentActionsWaitForAuthThenAllowAnySignedInMember() {
        listOf(NbRoute.Create, NbRoute.Sell, NbRoute.Share, NbRoute.Messages, NbRoute.MessagesRoom,
            NbRoute.EditItem, NbRoute.Profile, NbRoute.Clubs).forEach { route ->
            val requirement = requirementForRoute(route.path)
            assertEquals(GateDecision.Wait, gateDecision(requirement, GateSession.Loading))
            assertEquals(GateDecision.Redirect(NbRoute.Login.path), gateDecision(requirement, GateSession.SignedOut))
            assertEquals(GateDecision.Allow, gateDecision(requirement, GateSession.SignedIn))
        }
    }
}
