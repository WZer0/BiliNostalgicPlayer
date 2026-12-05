package com.rin.bilicacheplayer.io;

import android.os.ParcelFileDescriptor;

interface IBiliFileService {
    void destroy() = 16777114;
    ParcelFileDescriptor scanDownloadDirPipe(String rootPath) = 1;
    ParcelFileDescriptor openReadOnly(String path) = 2;
    boolean directoryExists(String path) = 3;
}
