using System.Text.Json;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using DomClient.Models;

namespace DomClient.ViewModels;

public partial class ApprovalItemViewModel : ViewModelBase
{
    private readonly Func<ApprovalItemViewModel, Task> _approve;
    private readonly Func<ApprovalItemViewModel, Task> _reject;

    public string Id { get; }
    public string DeviceName { get; }
    public string CapabilityName { get; }
    public string CapabilityVersion { get; }
    public string Purpose { get; }
    public string ParamsText { get; }
    public string WarningsText { get; }
    public bool HasWarnings { get; }
    public string RequesterText { get; }
    public string CreatedText { get; }
    public DateTimeOffset CreatedAt { get; }

    [ObservableProperty]
    private bool isBusy;

    public ApprovalItemViewModel(
        OperationItem operation,
        string deviceName,
        string capabilityName,
        Func<ApprovalItemViewModel, Task> approve,
        Func<ApprovalItemViewModel, Task> reject)
    {
        _approve = approve;
        _reject = reject;
        Id = operation.Id;
        DeviceName = string.IsNullOrWhiteSpace(deviceName) ? "未知设备" : deviceName;
        CapabilityName = string.IsNullOrWhiteSpace(capabilityName)
            ? operation.CapabilityKey
            : capabilityName;
        CapabilityVersion = operation.CapabilityVersion;
        Purpose = string.IsNullOrWhiteSpace(operation.Purpose) ? "未填写用途" : operation.Purpose;
        ParamsText = FormatParams(operation.Params);
        WarningsText = string.Join("\n", operation.Warnings ?? []);
        HasWarnings = !string.IsNullOrWhiteSpace(WarningsText);
        RequesterText = operation.RequesterType switch
        {
            "dsh" => "DSH 发起",
            "" => "未知来源",
            _ => $"{operation.RequesterType} 发起",
        };
        CreatedText = operation.CreatedAt == default
            ? "—"
            : operation.CreatedAt.ToLocalTime().ToString("yyyy-MM-dd HH:mm");
        CreatedAt = operation.CreatedAt;
    }

    [RelayCommand]
    private async Task ApproveAsync()
    {
        if (IsBusy)
        {
            return;
        }
        IsBusy = true;
        try
        {
            await _approve(this);
        }
        finally
        {
            IsBusy = false;
        }
    }

    [RelayCommand]
    private async Task RejectAsync()
    {
        if (IsBusy)
        {
            return;
        }
        IsBusy = true;
        try
        {
            await _reject(this);
        }
        finally
        {
            IsBusy = false;
        }
    }

    private static string FormatParams(Dictionary<string, JsonElement>? parameters)
    {
        if (parameters is null || parameters.Count == 0)
        {
            return "无参数";
        }
        var lines = new List<string>();
        foreach (var (key, value) in parameters)
        {
            lines.Add($"{key}：{FormatValue(value)}");
        }
        return string.Join("\n", lines);
    }

    private static string FormatValue(JsonElement value)
    {
        return value.ValueKind switch
        {
            JsonValueKind.String => value.GetString() ?? "",
            JsonValueKind.Number => value.GetRawText(),
            JsonValueKind.True => "是",
            JsonValueKind.False => "否",
            JsonValueKind.Null or JsonValueKind.Undefined => "—",
            JsonValueKind.Array => string.Join(
                "、",
                value.EnumerateArray().Select(FormatValue)),
            _ => value.GetRawText(),
        };
    }
}
