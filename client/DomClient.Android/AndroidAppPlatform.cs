using Android.Content;
using Android.OS;
using DomClient.Services;

namespace DomClient.Android;

public sealed class AndroidAppPlatform : IAppPlatform
{
    private const string PreferencesName = "dom_client";
    private readonly Context _context;
    private readonly ISharedPreferences _preferences;
    private bool _openApprovalsRequested;

    public AndroidAppPlatform(Context context)
    {
        _context = context;
        _preferences = context.GetSharedPreferences(PreferencesName, FileCreationMode.Private)!;
    }

    public string ClientType => "phone";

    public string UserAgent =>
        $"DOM-Android/1.0 ({Ascii(Build.Manufacturer)} {Ascii(Build.Model)}; Android {Build.VERSION.Release})";

    public bool SupportsNtfy => true;

    public event Action? ApprovalOpenRequested;

    public string? GetSetting(string key) => _preferences.GetString(key, null);

    public void SetSetting(string key, string? value)
    {
        var editor = _preferences.Edit()!;
        if (value is null)
        {
            editor.Remove(key);
        }
        else
        {
            editor.PutString(key, value);
        }
        editor.Apply();
    }

    public void StartNtfySubscription(string baseUrl, string topic, string token)
    {
        var intent = new Intent();
        intent.SetClassName(_context.PackageName!, "com.dom.ntfy.NtfySubscriberService");
        intent.SetAction("com.dom.ntfy.action.START");
        intent.PutExtra("base_url", baseUrl);
        intent.PutExtra("topic", topic);
        intent.PutExtra("token", token);
        _context.StartForegroundService(intent);
    }

    public void StopNtfySubscription()
    {
        var intent = new Intent();
        intent.SetClassName(_context.PackageName!, "com.dom.ntfy.NtfySubscriberService");
        intent.SetAction("com.dom.ntfy.action.STOP");
        _context.StopService(intent);
    }

    public bool ConsumeApprovalOpenRequest()
    {
        var requested = _openApprovalsRequested;
        _openApprovalsRequested = false;
        return requested;
    }

    public void HandleIntent(Intent? intent)
    {
        if (intent?.GetBooleanExtra("open_approvals", false) != true)
        {
            return;
        }
        _openApprovalsRequested = true;
        ApprovalOpenRequested?.Invoke();
    }

    private static string Ascii(string? value)
    {
        if (string.IsNullOrEmpty(value))
        {
            return "unknown";
        }
        return string.Concat(value.Select(character =>
            character is >= ' ' and <= '~' ? character : '?'));
    }
}
