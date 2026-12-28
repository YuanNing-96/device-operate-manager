using System.Text.Json;

namespace DomClient.Services;

public interface IAppPlatform
{
    string ClientType { get; }
    string UserAgent { get; }
    bool SupportsNtfy { get; }
    string? GetSetting(string key);
    void SetSetting(string key, string? value);
    void StartNtfySubscription(string baseUrl, string topic, string token);
    void StopNtfySubscription();
    bool ConsumeApprovalOpenRequest();
    event Action? ApprovalOpenRequested;
}

public static class AppPlatform
{
    public static IAppPlatform? Current { get; set; }
}

/// <summary>
/// Desktop fallback. The Android head supplies the notification service and
/// SharedPreferences implementation; the desktop build stores local settings
/// in the user profile and does not receive background notifications.
/// </summary>
public sealed class DesktopAppPlatform : IAppPlatform
{
    private readonly string _path;
    private readonly Dictionary<string, string?> _values;

    public DesktopAppPlatform()
    {
        _path = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "dom-client",
            "settings.json");
        _values = Load();
    }

    public string ClientType => "desktop";
    public string UserAgent => "DOM-Desktop/1.0";
    public bool SupportsNtfy => false;

    public event Action? ApprovalOpenRequested
    {
        add { }
        remove { }
    }

    public string? GetSetting(string key) =>
        _values.TryGetValue(key, out var value) ? value : null;

    public void SetSetting(string key, string? value)
    {
        if (value is null)
        {
            _values.Remove(key);
        }
        else
        {
            _values[key] = value;
        }
        Save();
    }

    public void StartNtfySubscription(string baseUrl, string topic, string token)
    {
    }

    public void StopNtfySubscription()
    {
    }

    public bool ConsumeApprovalOpenRequest() => false;

    private Dictionary<string, string?> Load()
    {
        try
        {
            if (!File.Exists(_path))
            {
                return new Dictionary<string, string?>();
            }
            var data = JsonSerializer.Deserialize<Dictionary<string, string?>>(
                File.ReadAllText(_path));
            return data ?? new Dictionary<string, string?>();
        }
        catch (Exception)
        {
            return new Dictionary<string, string?>();
        }
    }

    private void Save()
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(_path)!);
            File.WriteAllText(
                _path,
                JsonSerializer.Serialize(_values, new JsonSerializerOptions { WriteIndented = true }));
        }
        catch (Exception)
        {
            // Settings persistence is best effort; the UI still works in-memory.
        }
    }
}
