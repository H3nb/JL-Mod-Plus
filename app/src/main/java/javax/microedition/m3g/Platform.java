/*
 * Copyright (c) 2009 Nokia Corporation and/or its subsidiary(-ies).
 * All rights reserved.
 * This component and the accompanying materials are made available
 * under the terms of "Eclipse Public License v1.0"
 * which accompanies this distribution, and is available
 * at the URL "http://www.eclipse.org/legal/epl-v10.html".
 *
 * Initial Contributors:
 * Nokia Corporation - initial contribution.
 *
 * Contributors:
 *
 * Description:
 *
 */
/**
 * \file
 * \brief Target platform dependent Java module for Symbian.
 */

package javax.microedition.m3g;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * Implements platform-dependent functionality. At the moment, this
 * includes native finalization and some helper methods for
 * synchronizing 2D and 3D rendering.
 */
class Platform {

	private static ExecutorService executor;
	private static volatile Thread m3gThread;

	//------------------------------------------------------------------
	// Package private methods
	//------------------------------------------------------------------

	/**
	 * Executes given runnable in UI thread if caller thread is not UI thread
	 */
	static void executeInUIThread(M3gRunnable obj) {
		if (!uiThreadAvailable()) {
			throw new Error("Ui thread not available");
		}

		if (obj != null) {
			if (Thread.currentThread() != m3gThread) {
				Future<?> completion = executor.submit(obj);
				boolean interrupted = false;
				try {
					for (;;) {
						try {
							completion.get();
							break;
						} catch (InterruptedException e) {
							// JNI may still be binding or releasing a target. Do not
							// return control to the caller before its state is final.
							interrupted = true;
						}
					}
				} catch (ExecutionException e) {
					throw new RuntimeException(e.getCause());
				} finally {
					if (interrupted) Thread.currentThread().interrupt();
				}
			} else {
				// In this case we are in UI thread so just execute directly
				obj.run();
			}
			// Check if any exceptions occured in execution
			// and throw forward in caller thread
			obj.checkAndThrow();
		}
	}

	/**
	 * Check the UI thread / toolkit init status and store display if it is available
	 *
	 * @return true if either lcdui or eswt toolkit is initialized and ui thread is accessible
	 * otherwise false
	 */
	static synchronized boolean uiThreadAvailable() {
		if (executor == null) {
			// A racing caller must not observe an executor before JNI is available.
			System.loadLibrary("c++_shared");
			System.loadLibrary("javam3g");
			executor = Executors.newSingleThreadExecutor(r -> {
				m3gThread = new Thread(r, "M3G");
				return m3gThread;
			});
		}
		return true;
	}

	/**
	 * Registers an Object3D in the global handle-to-object map. The
	 * handle of the object must already be set at this point!
	 */
	static void registerFinalizer(Object3D obj) {
		//heuristicGC();
	}

	/**
	 * Registers a Graphics3D object (not derived from Object3D) for
	 * finalization.
	 */
	static void registerFinalizer(Graphics3D g3d) {
		//heuristicGC();
	}

	/**
	 * Registers an Interface object for finalization
	 */
	static void registerFinalizer(Interface m3g) {
	}

	/**
	 * Registers a Loader object for finalization
	 */
	static void registerFinalizer(Loader loader) {
	}

	/**
	 * Flushes all pending rendering to a Graphics context and blocks
	 * until finished
	 */
	static void sync(Graphics g) {
		//ToolkitInvoker invoker = ToolkitInvoker.getToolkitInvoker();
		//invoker.toolkitSync(invoker.getToolkit());
	}

	/**
	 * Flushes all pending rendering to an Image object
	 */
	static void sync(Image img) {
		//ToolkitInvoker invoker = ToolkitInvoker.getToolkitInvoker();
		//invoker.toolkitSync(invoker.getToolkit());
	}

	/**
	 * Finalizes the native peer of an interface
	 */
	static native void finalizeInterface(long handle);

	/**
	 * Finalizes the native peer of an object
	 * JCF: added this wrapper method so we could pass the toolkit handle to the native method.
	 */
	static void finalizeObject(long handle) {
		try {
			final long finalHandle = handle;
			executeInUIThread(
					new M3gRunnable() {
						@Override
						void doRun() {
							_finalizeObject(finalHandle);
						}
					});
		} catch (Exception e) {
			// do nothing
		}
	}

	/**
	 * Finalizes the native peer of an object associated with
	 * given Interface instance
	 */
	static void finalizeObject(long handle, Interface aInterface) {
		try {
			final long finalHandle = handle;
			executeInUIThread(
					new M3gRunnable() {
						@Override
						public void doRun() {
							_finalizeObject(finalHandle);
						}
					});
		} catch (Exception e) {
			// do nothing
		}
	}


	//------------------------------------------------------------------
	// Private methods
	//------------------------------------------------------------------

	/**
	 * Trigger GC if minimum free memory limit has been exceeded in the native side
	 */
	static void heuristicGC() {
	}

	private static native void _finalizeObject(long handle);
}

