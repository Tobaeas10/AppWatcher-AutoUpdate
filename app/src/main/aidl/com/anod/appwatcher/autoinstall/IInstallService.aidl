package com.anod.appwatcher.autoinstall;

import android.os.ParcelFileDescriptor;

interface IInstallService {
    // Reserved id required by Shizuku for the destroy transaction
    void destroy() = 16777114;

    // Installs the given apks (base + splits) as one session. Returns pm output, starts with "Success" when OK.
    String install(in ParcelFileDescriptor[] apks, in long[] sizes, String installer) = 1;
}
