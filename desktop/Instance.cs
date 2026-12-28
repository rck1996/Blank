using System.IO;
using System.IO.Pipes;
using System.Security.Cryptography;
using System.Text;

namespace Blank.Desktop;

/// <summary>
/// Keeps one copy of blank. per profile. Later copies hand over their address and leave, so two of them never write
/// the same history, and links from other apps open as tabs in the window that is already there.
/// </summary>
internal sealed class Instance : IDisposable
{
    private const int LongestAddress = 32 * 1024;
    private readonly string name;
    private readonly Mutex mutex;
    private readonly CancellationTokenSource stop = new();

    internal bool IsFirst { get; private set; }

    internal Instance(string profile)
    {
        string id = Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(profile.ToLowerInvariant())))[..16];
        name = $"blank-{Environment.UserName}-{id}";
        mutex = new Mutex(false, @"Local\" + name);
        TakeOver();
    }

    /// <summary>Becomes the first copy, unless another one is still open.</summary>
    internal bool TakeOver()
    {
        try { return IsFirst |= !IsFirst && mutex.WaitOne(0); }
        catch (AbandonedMutexException) { return IsFirst = true; }
    }

    /// <summary>Hands the address to the first copy. Returns false when it does not answer.</summary>
    internal bool Send(string address)
    {
        try
        {
            using var pipe = new NamedPipeClientStream(".", name, PipeDirection.Out, PipeOptions.CurrentUserOnly);
            pipe.Connect(4000);
            // Windows only lets the window come to the front if the copy the person just opened allows it.
            Native.AllowForeground(pipe);
            pipe.Write(Encoding.UTF8.GetBytes(address));
            return true;
        }
        catch (Exception ex) when (ex is IOException or TimeoutException or UnauthorizedAccessException) { return false; }
    }

    /// <summary>Calls <paramref name="receive"/> on a background thread for each copy that is opened later.</summary>
    internal async Task Listen(Action<string> receive)
    {
        var buffer = new byte[LongestAddress];
        while (!stop.IsCancellationRequested)
        {
            try
            {
                using var pipe = new NamedPipeServerStream(name, PipeDirection.In, 1, PipeTransmissionMode.Byte,
                    PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly);
                await pipe.WaitForConnectionAsync(stop.Token).ConfigureAwait(false);
                int length = await pipe.ReadAtLeastAsync(buffer, buffer.Length, throwOnEndOfStream: false, stop.Token).ConfigureAwait(false);
                receive(Encoding.UTF8.GetString(buffer, 0, length));
            }
            catch (OperationCanceledException) { return; }
            catch (IOException)
            {
                // That copy went away. Wait for the next one.
                await Task.Delay(200).ConfigureAwait(false);
            }
        }
    }

    public void Dispose()
    {
        if (stop.IsCancellationRequested) return;
        stop.Cancel();
        if (IsFirst) mutex.ReleaseMutex();
        mutex.Dispose();
    }
}
