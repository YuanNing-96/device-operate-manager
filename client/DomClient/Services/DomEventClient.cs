using System.Net.WebSockets;
using System.Text;
using System.Text.Json;
using DomClient.Models;

namespace DomClient.Services;

/// <summary>
/// Authenticated WebSocket for approval events. Each connection asks the API for a
/// short-lived ticket, reconnects with backoff, and receives a full snapshot before
/// incremental operation updates. ntfy remains the background notification path.
/// </summary>
public sealed class DomEventClient : IDisposable
{
    private readonly DomApiClient _api;
    private readonly JsonSerializerOptions _json = new(JsonSerializerDefaults.Web)
    {
        PropertyNameCaseInsensitive = true,
    };
    private readonly SemaphoreSlim _sendLock = new(1, 1);
    private CancellationTokenSource? _cts;
    private Task? _loop;

    public event Action<IReadOnlyList<OperationItem>>? SnapshotReceived;
    public event Action<OperationItem>? OperationReceived;
    public event Action<int>? PendingCountChanged;
    public event Action<bool>? ConnectionChanged;
    public event Action? Unauthorized;

    public DomEventClient(DomApiClient api)
    {
        _api = api;
    }

    public void Start()
    {
        if (_loop is not null)
        {
            return;
        }
        _cts = new CancellationTokenSource();
        _loop = RunAsync(_cts.Token);
    }

    public void Stop()
    {
        var cts = _cts;
        _cts = null;
        _loop = null;
        if (cts is null)
        {
            return;
        }
        cts.Cancel();
    }

    private async Task RunAsync(CancellationToken cancellationToken)
    {
        var reconnectDelay = TimeSpan.FromSeconds(2);
        while (!cancellationToken.IsCancellationRequested)
        {
            try
            {
                var ticket = await _api.CreateRealtimeTicketAsync(cancellationToken);
                using var socket = new ClientWebSocket();
                socket.Options.KeepAliveInterval = TimeSpan.FromSeconds(20);
                await socket.ConnectAsync(EventUri(ticket), cancellationToken);
                ConnectionChanged?.Invoke(true);
                await ReceiveAsync(socket, cancellationToken);
            }
            catch (OperationCanceledException) when (cancellationToken.IsCancellationRequested)
            {
                break;
            }
            catch (ApiException exception) when (exception.StatusCode == 401)
            {
                Unauthorized?.Invoke();
                break;
            }
            catch (Exception)
            {
                // Network interruptions and server restarts are expected; reconnect below.
            }
            finally
            {
                ConnectionChanged?.Invoke(false);
            }

            try
            {
                await Task.Delay(reconnectDelay, cancellationToken);
            }
            catch (OperationCanceledException)
            {
                break;
            }
        }
    }

    private async Task ReceiveAsync(ClientWebSocket socket, CancellationToken cancellationToken)
    {
        var buffer = new byte[8192];
        using var message = new MemoryStream();
        while (socket.State == WebSocketState.Open && !cancellationToken.IsCancellationRequested)
        {
            var result = await socket.ReceiveAsync(buffer, cancellationToken);
            if (result.MessageType == WebSocketMessageType.Close)
            {
                return;
            }
            message.Write(buffer, 0, result.Count);
            if (!result.EndOfMessage)
            {
                continue;
            }
            var payload = Encoding.UTF8.GetString(message.GetBuffer(), 0, (int)message.Length);
            message.SetLength(0);
            await HandleMessageAsync(socket, payload, cancellationToken);
        }
    }

    private async Task HandleMessageAsync(ClientWebSocket socket, string payload, CancellationToken cancellationToken)
    {
        using var document = JsonDocument.Parse(payload);
        var root = document.RootElement;
        if (!root.TryGetProperty("type", out var typeElement) || typeElement.ValueKind != JsonValueKind.String)
        {
            return;
        }
        var type = typeElement.GetString();
        if (root.TryGetProperty("pendingCount", out var pending) && pending.TryGetInt32(out var count))
        {
            PendingCountChanged?.Invoke(count);
        }
        switch (type)
        {
            case "snapshot":
                if (root.TryGetProperty("operations", out var operations))
                {
                    var items = operations.Deserialize<List<OperationItem>>(_json) ?? [];
                    SnapshotReceived?.Invoke(items);
                }
                break;
            case "operation":
                if (root.TryGetProperty("operation", out var operation))
                {
                    var item = operation.Deserialize<OperationItem>(_json);
                    if (item is not null)
                    {
                        OperationReceived?.Invoke(item);
                    }
                }
                break;
            case "ping":
                await SendAsync(socket, "{\"type\":\"pong\"}", cancellationToken);
                break;
        }
    }

    private async Task SendAsync(ClientWebSocket socket, string payload, CancellationToken cancellationToken)
    {
        await _sendLock.WaitAsync(cancellationToken);
        try
        {
            if (socket.State == WebSocketState.Open)
            {
                await socket.SendAsync(
                    Encoding.UTF8.GetBytes(payload),
                    WebSocketMessageType.Text,
                    true,
                    cancellationToken);
            }
        }
        finally
        {
            _sendLock.Release();
        }
    }

    private Uri EventUri(RealtimeTicket ticket)
    {
        var baseUri = new Uri(_api.BaseUrl);
        var path = string.IsNullOrWhiteSpace(ticket.Path) ? "/ws/events" : ticket.Path;
        var builder = new UriBuilder(baseUri)
        {
            Scheme = baseUri.Scheme == Uri.UriSchemeHttps ? "wss" : "ws",
            Path = baseUri.AbsolutePath.TrimEnd('/') + (path.StartsWith('/') ? path : "/" + path),
            Query = "ticket=" + Uri.EscapeDataString(ticket.Ticket),
        };
        return builder.Uri;
    }

    public void Dispose()
    {
        Stop();
    }
}
