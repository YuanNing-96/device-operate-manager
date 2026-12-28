using Avalonia.Threading;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using DomClient.Models;
using DomClient.Services;

namespace DomClient.ViewModels;

public partial class MainViewModel : ViewModelBase
{
    private const string ServerUrlKey = "server_url";
    private const string UsernameKey = "username";
    private const string TokenKey = "auth_token";

    private readonly IAppPlatform _platform;
    private DomApiClient? _api;

    public ApprovalsViewModel Approvals { get; }
    public SettingsViewModel Settings { get; }

    [ObservableProperty]
    private bool showLogin = true;

    [ObservableProperty]
    private bool showMain;

    [ObservableProperty]
    private bool isBusy;

    [ObservableProperty]
    private string serverUrl = "";

    [ObservableProperty]
    private string username = "";

    [ObservableProperty]
    private string password = "";

    [ObservableProperty]
    private string totpCode = "";

    [ObservableProperty]
    private bool totpRequired;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasError))]
    private string errorMessage = "";

    [ObservableProperty]
    private string currentUser = "";

    [ObservableProperty]
    private int selectedTab;

    public bool HasError => !string.IsNullOrWhiteSpace(ErrorMessage);

    public MainViewModel()
    {
        _platform = AppPlatform.Current ??= new DesktopAppPlatform();
        Approvals = new ApprovalsViewModel();
        Settings = new SettingsViewModel(_platform);
        _platform.ApprovalOpenRequested += OnApprovalOpenRequested;
        ServerUrl = _platform.GetSetting(ServerUrlKey) ?? "";
        Username = _platform.GetSetting(UsernameKey) ?? "";
        Dispatcher.UIThread.Post(() => _ = InitializeAsync());
    }

    private async Task InitializeAsync()
    {
        var token = _platform.GetSetting(TokenKey);
        if (string.IsNullOrWhiteSpace(token) || string.IsNullOrWhiteSpace(ServerUrl))
        {
            ShowLogin = true;
            ShowMain = false;
            return;
        }

        IsBusy = true;
        try
        {
            var api = CreateApi();
            api.SetToken(token);
            _api = api;
            var user = await api.MeAsync();
            EnterMain(user);
        }
        catch (ApiException exception) when (exception.StatusCode == 401)
        {
            ClearSession();
            ErrorMessage = "登录已过期，请重新登录";
        }
        catch (Exception exception)
        {
            ShowLogin = true;
            ShowMain = false;
            ErrorMessage = $"无法连接服务器：{exception.Message}";
        }
        finally
        {
            IsBusy = false;
        }
    }

    [RelayCommand]
    private async Task LoginAsync()
    {
        if (IsBusy)
        {
            return;
        }
        ErrorMessage = "";
        if (string.IsNullOrWhiteSpace(ServerUrl))
        {
            ErrorMessage = "请填写服务器地址";
            return;
        }
        if (string.IsNullOrWhiteSpace(Username) || string.IsNullOrWhiteSpace(Password))
        {
            ErrorMessage = "请填写用户名和密码";
            return;
        }

        IsBusy = true;
        try
        {
            _api?.Dispose();
            _api = CreateApi();
            var result = await _api.LoginAsync(
                Username.Trim(),
                Password,
                TotpRequired ? TotpCode.Trim() : "");
            var server = ServerUrl.Trim();
            ServerUrl = server;
            Username = Username.Trim();
            _platform.SetSetting(ServerUrlKey, server);
            _platform.SetSetting(UsernameKey, Username);
            _platform.SetSetting(TokenKey, result.Token);
            Password = "";
            TotpCode = "";
            TotpRequired = false;
            EnterMain(result.User);
        }
        catch (ApiException exception)
        {
            if (exception.Code is "totp_required" or "invalid_totp")
            {
                TotpRequired = true;
                if (exception.Code == "invalid_totp")
                {
                    TotpCode = "";
                }
            }
            ErrorMessage = exception.Message;
        }
        catch (Exception exception)
        {
            ErrorMessage = $"无法连接服务器：{exception.Message}";
        }
        finally
        {
            IsBusy = false;
        }
    }

    [RelayCommand]
    private async Task LogoutAsync()
    {
        if (IsBusy)
        {
            return;
        }
        IsBusy = true;
        try
        {
            if (_api is not null)
            {
                try
                {
                    await _api.LogoutAsync();
                }
                catch (Exception)
                {
                    // A logout should clear the local session even if the server is unreachable.
                }
            }
            ClearSession();
            ErrorMessage = "";
        }
        finally
        {
            IsBusy = false;
        }
    }

    private DomApiClient CreateApi()
    {
        var api = new DomApiClient(ServerUrl, _platform.ClientType, _platform.UserAgent);
        api.Unauthorized += OnUnauthorized;
        return api;
    }

    private void EnterMain(UserInfo user)
    {
        CurrentUser = user.Username;
        ShowLogin = false;
        ShowMain = true;
        SelectedTab = 0;
        Approvals.Attach(_api!);
        Approvals.Start();
        Settings.StartIfEnabled();
        _platform.ConsumeApprovalOpenRequest();
    }

    private void OnUnauthorized()
    {
        Dispatcher.UIThread.Post(() => _ = HandleUnauthorizedAsync());
    }

    private Task HandleUnauthorizedAsync()
    {
        if (ShowLogin)
        {
            return Task.CompletedTask;
        }
        ClearSession();
        ErrorMessage = "登录已过期，请重新登录";
        return Task.CompletedTask;
    }

    private void ClearSession()
    {
        _api?.Dispose();
        _api = null;
        _platform.SetSetting(TokenKey, null);
        Approvals.Detach();
        Settings.StopServiceOnLogout();
        ShowMain = false;
        ShowLogin = true;
        CurrentUser = "";
        Password = "";
        TotpCode = "";
        TotpRequired = false;
        SelectedTab = 0;
    }

    private void OnApprovalOpenRequested()
    {
        Dispatcher.UIThread.Post(() =>
        {
            if (ShowMain)
            {
                SelectedTab = 0;
                Approvals.RefreshNow();
            }
        });
    }
}
