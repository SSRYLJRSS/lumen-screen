// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package android.hardware.display;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;

/** compileOnly stub for hidden AIDL android.hardware.display.IVirtualDisplayCallback (target SDK 37). */
public interface IVirtualDisplayCallback extends IInterface {
  abstract class Stub extends Binder implements IVirtualDisplayCallback {
    public static IVirtualDisplayCallback asInterface(IBinder obj) {
      throw new RuntimeException("Stub!");
    }

    @Override
    public IBinder asBinder() {
      throw new RuntimeException("Stub!");
    }
  }

  void onPaused();

  void onResumed();

  void onStopped();
}
