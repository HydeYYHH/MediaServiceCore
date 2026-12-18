package com.liskovsoft.youtubeapi.videoinfo.V2
import org.junit.Assert.*
import org.junit.Test
class PageActionPopupOwnershipTest {
    @Test fun ordinaryPopupKeepsEachItemsFeedbackIdentity() {
        val root=jsonObject("""{"buttonRenderer":{"serviceEndpoint":{"openPopupAction":{"popup":{"menuRenderer":{"items":[
            {"menuServiceItemRenderer":{"serviceEndpoint":{"feedbackEndpoint":{"feedbackToken":"video","uiActions":{"hideUnhideUis":{}}}}}},
            {"menuServiceItemRenderer":{"serviceEndpoint":{"feedbackEndpoint":{"feedbackToken":"channel","uiActions":{"hideEnclosingContainerUis":{}}}}}}
        ]}}}}}}""")!!
        val actions=pageActions(root)
        assertEquals("video",actions.single {it.kind==MenuActionKind.NotInterested}.kindToken)
        assertEquals("channel",actions.single {it.kind==MenuActionKind.DontRecommendChannel}.kindToken)
    }
    @Test fun aConfirmationInsideAnOrdinaryMenuDoesNotPromoteItsFeedback() {
        val root=jsonObject("""{"buttonRenderer":{"serviceEndpoint":{"openPopupAction":{"popup":{"menuRenderer":{"items":[
            {"confirmDialogRenderer":{"confirmButton":{"buttonRenderer":{"serviceEndpoint":{"feedbackEndpoint":{
              "feedbackToken":"confirmation-only","uiActions":{"hideEnclosingContainer":true}}}}}}}
        ]}}}}}}""")!!
        val actions=pageActions(root)
        assertTrue(actions.none {it.kind!=null || it.kindToken!=null})
        assertTrue(actions.none {it.feedbackToken()=="confirmation-only"})
    }
}
