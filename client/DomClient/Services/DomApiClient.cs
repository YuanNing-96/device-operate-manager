using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
using DomClient.Models;

namespace DomClient.Services;

public sealed class ApiException : Exception
{
    public int StatusCode { get; }
    public string? Code { get; }

    public ApiException(int statusCode, string? code, string message) : base(message)
    {
        StatusCode = statusCode;
        Code = code;
    }
}

public sealed class DomApiClient : IDisposable
{
    private readonly HttpClient _http;
    private readonly JsonSerializerOptions _json = new(JsonSerializerDefaults.Web)
    {
        PropertyNameCaseInsensitive = true,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };
    private string? _token;

    public string BaseUrl { get; }
    public string ClientType { get; }
    public event Action? Unauthorized;

    public DomApiClient(string baseUrl, string clientType, string userAgent)
    {
        if (!Uri.TryCreate(baseUrl.Trim().TrimEnd('/') + "/", UriKind.Absolute, out var uri) ||
            (uri.Scheme != Uri.UriSchemeHttp && uri.Scheme != Uri.UriSchemeHttps))
        {
            throw new ApiException(0, "invalid_server_url", "服务器地址无效，请填写 http(s):// 开头的地址");
        }
        BaseUrl = uri.ToString();
        ClientType = clientType;
        _http = new HttpClient
        {
            BaseAddress = uri,
            Timeout = TimeSpan.FromSeconds(25),
        };
        _http.DefaultRequestHeaders.Accept.ParseAdd("application/json");
        if (!string.IsNullOrWhiteSpace(userAgent))
        {
            _http.DefaultRequestHeaders.TryAddWithoutValidation("User-Agent", userAgent);
        }
    }

    public void SetToken(string? token) => _token = token;

    public string? Token => _token;

    public async Task<LoginResult> LoginAsync(
        string username,
        string password,
        string? totpCode,
        CancellationToken cancellationToken = default)
    {
        var payload = new Dictionary<string, object?>
        {
            ["username"] = username,
            ["password"] = password,
            ["clientType"] = ClientType,
        };
        if (!string.IsNullOrWhiteSpace(totpCode))
        {
            payload["totpCode"] = totpCode;
        }
        var request = new HttpRequestMessage(HttpMethod.Post, "api/auth/login")
        {
            Content = JsonContent.Create(payload, options: _json),
        };
        var result = await SendAsync<LoginResult>(request, authenticated: false, cancellationToken);
        _token = result.Token;
        return result;
    }

    public Task<UserInfo> MeAsync(CancellationToken cancellationToken = default)
    {
        var request = new HttpRequestMessage(HttpMethod.Get, "api/auth/me");
        return SendAsync<UserInfo>(request, authenticated: true, cancellationToken);
    }

    public async Task LogoutAsync(CancellationToken cancellationToken = default)
    {
        var request = new HttpRequestMessage(HttpMethod.Post, "api/auth/logout");
        await SendNoContentAsync(request, authenticated: true, cancellationToken);
        _token = null;
    }

    public Task<List<OperationItem>> ListOperationsAsync(CancellationToken cancellationToken = default)
    {
        var request = new HttpRequestMessage(HttpMethod.Get, "api/operations");
        return SendAsync<List<OperationItem>>(request, authenticated: true, cancellationToken);
    }

    public Task<RealtimeTicket> CreateRealtimeTicketAsync(CancellationToken cancellationToken = default)
    {
        var request = new HttpRequestMessage(HttpMethod.Post, "api/realtime/ticket");
        return SendAsync<RealtimeTicket>(request, authenticated: true, cancellationToken);
    }

    public Task<List<DeviceInfo>> ListDevicesAsync(CancellationToken cancellationToken = default)
    {
        var request = new HttpRequestMessage(HttpMethod.Get, "api/devices");
        return SendAsync<List<DeviceInfo>>(request, authenticated: true, cancellationToken);
    }

    public Task<List<CapabilityInfo>> ListCapabilitiesAsync(CancellationToken cancellationToken = default)
    {
        var request = new HttpRequestMessage(HttpMethod.Get, "api/capabilities");
        return SendAsync<List<CapabilityInfo>>(request, authenticated: true, cancellationToken);
    }

    public Task<OperationItem> ApproveAsync(
        string operationId,
        string mode,
        string? note,
        CancellationToken cancellationToken = default)
    {
        var request = new HttpRequestMessage(
            HttpMethod.Post,
            $"api/operations/{Uri.EscapeDataString(operationId)}/approve")
        {
            Content = JsonContent.Create(new { mode, note }, options: _json),
        };
        return SendAsync<OperationItem>(request, authenticated: true, cancellationToken);
    }

    public Task<OperationItem> RejectAsync(
        string operationId,
        string? note,
        CancellationToken cancellationToken = default)
    {
        var request = new HttpRequestMessage(
            HttpMethod.Post,
            $"api/operations/{Uri.EscapeDataString(operationId)}/reject")
        {
            Content = JsonContent.Create(new { note }, options: _json),
        };
        return SendAsync<OperationItem>(request, authenticated: true, cancellationToken);
    }

    private async Task<T> SendAsync<T>(
        HttpRequestMessage request,
        bool authenticated,
        CancellationToken cancellationToken)
    {
        using (request)
        {
            if (authenticated && !string.IsNullOrWhiteSpace(_token))
            {
                request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", _token);
            }
            using var response = await _http.SendAsync(request, cancellationToken);
            var text = await response.Content.ReadAsStringAsync(cancellationToken);
            if (!response.IsSuccessStatusCode)
            {
                throw await BuildErrorAsync(response.StatusCode, text, authenticated);
            }
            if (string.IsNullOrWhiteSpace(text))
            {
                throw new ApiException((int)response.StatusCode, "empty_response", "服务器返回了空响应");
            }
            return JsonSerializer.Deserialize<T>(text, _json)
                ?? throw new ApiException((int)response.StatusCode, "invalid_response", "服务器响应格式不正确");
        }
    }

    private async Task SendNoContentAsync(
        HttpRequestMessage request,
        bool authenticated,
        CancellationToken cancellationToken)
    {
        using (request)
        {
            if (authenticated && !string.IsNullOrWhiteSpace(_token))
            {
                request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", _token);
            }
            using var response = await _http.SendAsync(request, cancellationToken);
            var text = await response.Content.ReadAsStringAsync(cancellationToken);
            if (!response.IsSuccessStatusCode)
            {
                throw await BuildErrorAsync(response.StatusCode, text, authenticated);
            }
        }
    }

    private Task<ApiException> BuildErrorAsync(HttpStatusCode statusCode, string body, bool authenticated)
    {
        if (statusCode == HttpStatusCode.Unauthorized && authenticated)
        {
            Unauthorized?.Invoke();
        }
        string? code = null;
        string? message = null;
        if (!string.IsNullOrWhiteSpace(body))
        {
            try
            {
                using var document = JsonDocument.Parse(body);
                if (document.RootElement.TryGetProperty("error", out var error))
                {
                    code = error.GetString();
                }
                if (document.RootElement.TryGetProperty("message", out var detail))
                {
                    message = detail.GetString();
                }
            }
            catch (JsonException)
            {
                // Fall back to the HTTP status message below.
            }
        }
        return Task.FromResult(new ApiException(
            (int)statusCode,
            code,
            string.IsNullOrWhiteSpace(message) ? $"请求失败（HTTP {(int)statusCode}）" : message));
    }

    public void Dispose()
    {
        _http.Dispose();
    }
}
