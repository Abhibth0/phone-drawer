package com.abhishek.phonedrawer

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.EntryPointAccessors
import java.io.File

/** Everything these tests create lives in one clearly named folder that is removed afterwards. */
object DeviceSupport {
    val context: Context get() = ApplicationProvider.getApplicationContext()
    val app: TestAccess get() = EntryPointAccessors.fromApplication(context, TestAccess::class.java)
    val folder: File get() = File(Environment.getExternalStorageDirectory(), "PhoneDrawerTest")

    fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes().decodeToString() }
    }

    fun grantStorage() {
        val name = context.packageName
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            shell("appops set --uid $name MANAGE_EXTERNAL_STORAGE allow")
            shell("appops set $name MANAGE_EXTERNAL_STORAGE allow")
        } else {
            shell("pm grant $name ${Manifest.permission.READ_EXTERNAL_STORAGE}")
            shell("pm grant $name ${Manifest.permission.WRITE_EXTERNAL_STORAGE}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) shell("pm grant $name ${Manifest.permission.POST_NOTIFICATIONS}")
        app.access().refresh()
    }

    fun freshFolder(): File {
        folder.deleteRecursively()
        check(folder.mkdirs()) { "No storage access" }
        return folder
    }
}
