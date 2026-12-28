using Avalonia;
using DomClient.Services;

namespace DomClient.Desktop;

internal static class Program
{
    [STAThread]
    public static void Main(string[] args)
    {
        AppPlatform.Current = new DesktopAppPlatform();
        BuildAvaloniaApp().StartWithClassicDesktopLifetime(args);
    }

    public static AppBuilder BuildAvaloniaApp() =>
        AppBuilder.Configure<App>()
            .UsePlatformDetect()
            .WithInterFont()
            .LogToTrace();
}
