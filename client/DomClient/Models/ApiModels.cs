using System.Text.Json;

namespace DomClient.Models;

public sealed class UserInfo
{
    public string Id { get; set; } = "";
    public string Username { get; set; } = "";
    public bool TotpEnabled { get; set; }
}

public sealed class LoginResult
{
    public string Token { get; set; } = "";
    public UserInfo User { get; set; } = new();
}

public sealed class RealtimeTicket
{
    public string Ticket { get; set; } = "";
    public DateTimeOffset ExpiresAt { get; set; }
    public string Path { get; set; } = "";
}

public sealed class OperationItem
{
    public string Id { get; set; } = "";
    public string RequesterType { get; set; } = "";
    public string? RequesterId { get; set; }
    public string DeviceId { get; set; } = "";
    public string CapabilityKey { get; set; } = "";
    public string CapabilityVersion { get; set; } = "";
    public Dictionary<string, JsonElement>? Params { get; set; }
    public string? Purpose { get; set; }
    public string Status { get; set; } = "";
    public List<string>? Warnings { get; set; }
    public DateTimeOffset CreatedAt { get; set; }
    public DateTimeOffset UpdatedAt { get; set; }
}

public sealed class DeviceInfo
{
    public string Id { get; set; } = "";
    public string Name { get; set; } = "";
}

public sealed class CapabilityInfo
{
    public string Key { get; set; } = "";
    public string Name { get; set; } = "";
}
