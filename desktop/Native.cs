using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;

namespace Blank.Desktop;

internal static class Native
{
    internal const int WmNcHitTest = 0x84, WmNcLeftDown = 0xA1, WmNcLeftUp = 0xA2, WmNcMouseLeave = 0x2A2;
    internal const int HitMaximize = 9;

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(nint window, int attribute, in int value, int size);

    [DllImport("user32.dll")]
    private static extern int GetSystemMetricsForDpi(int index, uint dpi);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool SetWindowPos(nint window, nint after, int x, int y, int width, int height, uint flags);

    /// <summary>Makes the thin border that Windows draws around the window match the theme.</summary>
    internal static void UseDarkFrame(Window window, bool dark)
    {
        const int immersiveDarkMode = 20;
        _ = DwmSetWindowAttribute(new WindowInteropHelper(window).Handle, immersiveDarkMode, dark ? 1 : 0, sizeof(int));
    }

    /// <summary>How far a maximized window reaches past the edges of the screen, in the units of the interface.</summary>
    internal static double MaximizedOverhang(double scale)
    {
        const int frame = 32, paddedBorder = 92;
        uint dpi = (uint)Math.Round(96 * scale);
        return (GetSystemMetricsForDpi(frame, dpi) + GetSystemMetricsForDpi(paddedBorder, dpi)) / scale;
    }

    /// <summary>Places a window by screen pixels, which stays right when monitors have different scales.</summary>
    internal static void Cover(Window window, Point topLeft, Point bottomRight)
    {
        const uint noZOrderNoActivate = 0x14;
        SetWindowPos(new WindowInteropHelper(window).Handle, 0, (int)topLeft.X, (int)topLeft.Y,
            (int)(bottomRight.X - topLeft.X), (int)(bottomRight.Y - topLeft.Y), noZOrderNoActivate);
    }

    /// <summary>Brings a minimized window back before returning. The usual command waits in a queue that a disabled window ignores.</summary>
    internal static void Restore(Window window)
    {
        const int restore = 9;
        if (window.WindowState == WindowState.Minimized) ShowWindow(new System.Windows.Interop.WindowInteropHelper(window).Handle, restore);
    }

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool ShowWindow(nint window, int command);

    [DllImport("kernel32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetNamedPipeServerProcessId(Microsoft.Win32.SafeHandles.SafePipeHandle pipe, out uint process);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool AllowSetForegroundWindow(uint process);

    /// <summary>Lets the process at the other end bring its window to the front.</summary>
    internal static void AllowForeground(System.IO.Pipes.NamedPipeClientStream pipe)
    {
        if (GetNamedPipeServerProcessId(pipe.SafePipeHandle, out uint process)) AllowSetForegroundWindow(process);
    }

    internal static Point ScreenPoint(nint packed) => new((short)(packed & 0xffff), (short)((packed >> 16) & 0xffff));
}
