package com.shamar.safechat

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Firebase wakes the app when it was closed; the real (encrypted) messages then come over the relay. */
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        App.get().repo.registerPush(token)
    }

    override fun onMessageReceived(msg: RemoteMessage) {
        if (!App.get().prefs.registered) return
        ChatService.start(this)
    }
}
