// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.hunt;

/** What the helper answers. Only these questions: it runs nothing it is told to. */
interface IShell {
    /** Shizuku's own way to end it. */
    void destroy() = 16777114;
    /** Who it is, and what the phone says about its cameras to the debugging shell only. */
    String facts() = 1;
    /** The same trials as in the app, made with the rights of the shell. */
    String ask(String jobs) = 2;
    void halt() = 3;
    /** Looks at the cameras in use, once a second, until told to stop. */
    void watch(boolean on) = 4;
    /** What was seen since then: sessions, then settings that changed. */
    String seen() = 5;
    String changed() = 6;
    /** What the camera driver wrote in the phone's journal lately. */
    String log() = 7;
    /** Every setting the driver knows, by name, with its kind. */
    String names() = 8;
}
