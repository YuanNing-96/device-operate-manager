using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using DomClient.Services;

namespace DomClient.ViewModels;

public partial class SettingsViewModel : ViewModelBase
{
    public const string NtfyUrlKey = "ntfy_url";
    public const string NtfyTopicKey = "ntfy_topic";
    public const string NtfyTokenKey = "ntfy_token";
    public const string NotificationsEnabledKey = "notifications_enabled";

    private readonly IAppPlatform _platform;

    public bool SupportsNtfy => _platform.SupportsNtfy;

    [ObservableProperty]
    private string ntfyUrl = "";

    [ObservableProperty]
    private string ntfyTopic = "dom-approvals";

    [ObservableProperty]
    private string ntfyToken = "";

    [ObservableProperty]
    private bool notificationsEnabled;

    [ObservableProperty]
    private string statusMessage = "";

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasError))]
    private string errorMessage = "";

    public bool HasError => !string.IsNullOrWhiteSpace(ErrorMessage);

    public SettingsViewModel(IAppPlatform platform)
    {
        _platform = platform;
        Load();
    }

    public void Load()
    {
        NtfyUrl = _platform.GetSetting(NtfyUrlKey) ?? "";
        NtfyTopic = _platform.GetSetting(NtfyTopicKey) ?? "dom-approvals";
        NtfyToken = _platform.GetSetting(NtfyTokenKey) ?? "";
        NotificationsEnabled = _platform.GetSetting(NotificationsEnabledKey) == "true";
        StatusMessage = NotificationsEnabled ? "通知已开启" : "通知未开启";
    }

    public void StartIfEnabled()
    {
        if (!SupportsNtfy)
        {
            return;
        }
        if (NotificationsEnabled && HasCompleteConfiguration())
        {
            _platform.StartNtfySubscription(NtfyUrl.Trim(), NtfyTopic.Trim(), NtfyToken.Trim());
            StatusMessage = "通知已开启";
        }
    }

    public void StopServiceOnLogout()
    {
        _platform.StopNtfySubscription();
        StatusMessage = "通知已暂停，登录后会自动恢复";
    }

    [RelayCommand]
    private void EnableNotifications()
    {
        ErrorMessage = "";
        if (!SupportsNtfy)
        {
            ErrorMessage = "当前客户端不支持后台通知";
            return;
        }
        if (!HasCompleteConfiguration())
        {
            ErrorMessage = "请填写 ntfy 地址、主题和只读 token";
            return;
        }
        if (!Uri.TryCreate(NtfyUrl.Trim(), UriKind.Absolute, out var uri) ||
            (uri.Scheme != Uri.UriSchemeHttp && uri.Scheme != Uri.UriSchemeHttps))
        {
            ErrorMessage = "ntfy 地址无效，请填写 http(s):// 开头的地址";
            return;
        }

        NtfyUrl = NtfyUrl.Trim();
        NtfyTopic = NtfyTopic.Trim();
        NtfyToken = NtfyToken.Trim();
        _platform.SetSetting(NtfyUrlKey, NtfyUrl);
        _platform.SetSetting(NtfyTopicKey, NtfyTopic);
        _platform.SetSetting(NtfyTokenKey, NtfyToken);
        _platform.SetSetting(NotificationsEnabledKey, "true");
        _platform.StartNtfySubscription(NtfyUrl, NtfyTopic, NtfyToken);
        NotificationsEnabled = true;
        StatusMessage = "通知已开启";
    }

    [RelayCommand]
    private void DisableNotifications()
    {
        ErrorMessage = "";
        _platform.StopNtfySubscription();
        _platform.SetSetting(NotificationsEnabledKey, "false");
        NotificationsEnabled = false;
        StatusMessage = "通知已关闭";
    }

    private bool HasCompleteConfiguration() =>
        !string.IsNullOrWhiteSpace(NtfyUrl) &&
        !string.IsNullOrWhiteSpace(NtfyTopic) &&
        !string.IsNullOrWhiteSpace(NtfyToken);
}
