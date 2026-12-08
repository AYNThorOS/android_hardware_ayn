/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.hal

import android.os.DeadObjectException
import android.os.IBinder
import android.os.IInterface
import android.os.RemoteException
import android.os.ServiceManager
import android.os.ServiceSpecificException
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vendor.ayn.hardware.handheld.IFan
import vendor.ayn.hardware.handheld.IGamepad
import vendor.ayn.hardware.handheld.ILighting
import vendor.ayn.hardware.handheld.IPerformance

/** The interfaces of the vendor.ayn.hardware.handheld HAL. */
object Handheld {
    private const val PREFIX = "vendor.ayn.hardware.handheld."

    val fan = HalService("${PREFIX}IFan/default") { IFan.Stub.asInterface(it) }
    val gamepad = HalService("${PREFIX}IGamepad/default") { IGamepad.Stub.asInterface(it) }
    val lighting = HalService("${PREFIX}ILighting/default") { ILighting.Stub.asInterface(it) }
    val performance =
        HalService("${PREFIX}IPerformance/default") { IPerformance.Stub.asInterface(it) }
}

/** Thrown into a failed [Result] when the HAL doesn't declare the interface. */
class ServiceUnavailableException(instance: String) : Exception("$instance is not declared")

/**
 * Lazily connects to one HAL instance. All binder work runs on a single background thread per
 * service so calls stay ordered (a slider's last value always wins) and never block the UI.
 */
class HalService<T : IInterface>(
    private val instance: String,
    private val asInterface: (IBinder) -> T,
) {
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val mutex = Mutex()

    @Volatile private var cached: T? = null
    @Volatile private var declared: Boolean? = null

    private val deathRecipient =
        object : IBinder.DeathRecipient {
            override fun binderDied() {
                Log.w(TAG, "$instance died")
                cached = null
            }
        }

    /** Whether the device declares this interface in its VINTF manifest. */
    suspend fun isDeclared(): Boolean =
        declared
            ?: withContext(dispatcher) {
                ServiceManager.isDeclared(instance).also { declared = it }
            }

    private suspend fun connect(): T? {
        cached?.let {
            return it
        }
        return mutex.withLock {
            cached
                ?: run {
                    if (!isDeclared()) return@run null
                    // Blocks until the service is up; only reached off the main thread.
                    val binder = ServiceManager.waitForDeclaredService(instance) ?: return@run null
                    try {
                        binder.linkToDeath(deathRecipient, 0)
                    } catch (e: RemoteException) {
                        return@run null
                    }
                    asInterface(binder).also { cached = it }
                }
        }
    }

    /** Runs [block] against the service off the main thread. */
    suspend fun <R> call(block: (T) -> R): Result<R> =
        withContext(dispatcher) {
            val service = connect()
            if (service == null) {
                Result.failure(ServiceUnavailableException(instance))
            } else {
                try {
                    Result.success(block(service))
                } catch (e: DeadObjectException) {
                    cached = null
                    Log.e(TAG, "$instance died during a call", e)
                    Result.failure(e)
                } catch (e: RemoteException) {
                    Log.e(TAG, "$instance call failed", e)
                    Result.failure(e)
                } catch (e: ServiceSpecificException) {
                    Log.e(TAG, "$instance returned error ${e.errorCode}", e)
                    Result.failure(e)
                } catch (e: IllegalArgumentException) {
                    Log.e(TAG, "$instance rejected a value", e)
                    Result.failure(e)
                } catch (e: IllegalStateException) {
                    // EX_ILLEGAL_STATE, e.g. the gamepad MCU is off or updating.
                    Log.w(TAG, "$instance can't do this now", e)
                    Result.failure(e)
                } catch (e: UnsupportedOperationException) {
                    Log.w(TAG, "$instance doesn't support this call", e)
                    Result.failure(e)
                } catch (e: SecurityException) {
                    Log.e(TAG, "Not allowed to use $instance", e)
                    Result.failure(e)
                }
            }
        }

    private companion object {
        const val TAG = "ThorCenterHal"
    }
}
