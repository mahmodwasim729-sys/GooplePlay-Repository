package com.yonukitube.goopleplay.installer;

import android.os.ParcelFileDescriptor;

interface IInstallerService {
    void destroy() = 16777114;
    String installApk(in ParcelFileDescriptor apk, long size) = 1;
    String checkInstalled(String packageName) = 2;
    String openApp(String packageName) = 3;
    String uninstallApp(String packageName) = 4;
}
