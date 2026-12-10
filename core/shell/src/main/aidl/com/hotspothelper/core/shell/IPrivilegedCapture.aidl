package com.hotspothelper.core.shell;

// Binder interface of the privileged capture process.
// Only the app binds it; arguments are still re-validated on the privileged side.
interface IPrivilegedCapture {
    // Starts tcpdump with argv and returns the read end of its stdout pipe.
    ParcelFileDescriptor start(in String[] argv, String pidFile);

    // Read end of tcpdump's stderr pipe; valid after start().
    ParcelFileDescriptor takeStderr();

    // Asks tcpdump to print its packet counters (SIGUSR1).
    void requestStats();

    // Stops tcpdump: SIGTERM, then SIGKILL after a grace period.
    void stop();

    // PID of the running tcpdump, or -1.
    int pid();
}
