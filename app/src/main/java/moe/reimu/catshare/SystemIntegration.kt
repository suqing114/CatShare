package moe.reimu.catshare

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import moe.reimu.catshare.services.GattServerService

/**
 * Hooks that make CatShare behave like a built-in system feature when it is installed as a
 * privileged system app (MikuUI liuqin): a pinned share-sheet entry and receive-at-boot.
 */
object SystemIntegration {
    private const val TAG = "CatShareSystem"

    // Read by MikuUI's IntentResolver: the component pinned to the front of the share sheet.
    private const val SHARE_SHEET_COMPONENT = "miku_share_sheet_component"

    // Earlier builds took this one instead; Google Play services owns it and Settings also uses
    // it to share Wi-Fi credentials, so it is only ever given back here.
    private const val NEARBY_SHARING_COMPONENT = "nearby_sharing_component"
    private const val PREF_PREVIOUS_COMPONENT = "previousNearbyComponent"

    fun ownShareComponent(context: Context): String =
        ComponentName(context, ShareActivity::class.java).flattenToString()

    private fun canWriteSecureSettings(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** Pins 互传 to the front of the system share sheet, or unpins it. */
    fun applyShareSheetSlot(context: Context, enabled: Boolean) {
        if (!canWriteSecureSettings(context)) {
            Log.w(TAG, "WRITE_SECURE_SETTINGS not granted; leaving the share sheet alone")
            return
        }
        val resolver = context.contentResolver
        val own = ownShareComponent(context)
        try {
            val current = Settings.Secure.getString(resolver, SHARE_SHEET_COMPONENT)
            if (enabled && current != own) {
                Settings.Secure.putString(resolver, SHARE_SHEET_COMPONENT, own)
                Log.i(TAG, "Pinned to the share sheet")
            } else if (!enabled && current == own) {
                Settings.Secure.putString(resolver, SHARE_SHEET_COMPONENT, "")
                Log.i(TAG, "Unpinned from the share sheet")
            }
            giveBackNearbySlot(context, own)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update the share sheet", e)
        }
    }

    private fun giveBackNearbySlot(context: Context, own: String) {
        val resolver = context.contentResolver
        val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)
        if (Settings.Secure.getString(resolver, NEARBY_SHARING_COMPONENT) == own) {
            val previous = prefs.getString(PREF_PREVIOUS_COMPONENT, "") ?: ""
            Settings.Secure.putString(resolver, NEARBY_SHARING_COMPONENT, previous)
            Log.i(TAG, "Gave the nearby sharing setting back to '$previous'")
        }
        prefs.edit { remove(PREF_PREVIOUS_COMPONENT) }
    }

    /** Starts the BLE receiver (advertising + GATT server) if Bluetooth is on. */
    fun startReceiverIfPossible(context: Context) {
        val needed = listOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
        )
        if (needed.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            Log.i(TAG, "Bluetooth permissions missing; not starting the receiver")
            return
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            Log.i(TAG, "Bluetooth is off; not starting the receiver")
            return
        }
        GattServerService.start(context)
    }
}
