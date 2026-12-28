using System.Collections.ObjectModel;
using Avalonia.Threading;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using DomClient.Models;
using DomClient.Services;

namespace DomClient.ViewModels;

public partial class ApprovalsViewModel : ViewModelBase
{
    private readonly ObservableCollection<ApprovalItemViewModel> _items = new();
    private DomApiClient? _api;
    private DomEventClient? _events;
    private Dictionary<string, string> _deviceNames = new();
    private Dictionary<string, string> _capabilityNames = new();

    public ObservableCollection<ApprovalItemViewModel> Items => _items;

    [ObservableProperty]
    private bool isLoading;

    [ObservableProperty]
    private bool isEmpty = true;

    [ObservableProperty]
    private int pendingCount;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasError))]
    private string errorMessage = "";

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasMessage))]
    private string message = "";

    public bool HasError => !string.IsNullOrWhiteSpace(ErrorMessage);

    public bool HasMessage => !string.IsNullOrWhiteSpace(Message);

    public void Attach(DomApiClient api)
    {
        Detach();
        _api = api;
    }

    public void Start()
    {
        StopEvents();
        if (_api is null)
        {
            return;
        }
        _events = new DomEventClient(_api);
        _events.SnapshotReceived += OnSnapshot;
        _events.OperationReceived += OnOperation;
        _events.PendingCountChanged += OnRealtimePendingCount;
        _events.Start();
        _ = LoadAsync();
    }

    public void RefreshNow()
    {
        _ = LoadAsync();
    }

    public void Detach()
    {
        StopEvents();
        _api = null;
        _items.Clear();
        PendingCount = 0;
        IsEmpty = true;
        ErrorMessage = "";
        Message = "";
    }

    private void StopEvents()
    {
        if (_events is null)
        {
            return;
        }
        _events.SnapshotReceived -= OnSnapshot;
        _events.OperationReceived -= OnOperation;
        _events.PendingCountChanged -= OnRealtimePendingCount;
        _events.Stop();
        _events.Dispose();
        _events = null;
    }

    private void OnSnapshot(IReadOnlyList<OperationItem> operations)
    {
        Dispatcher.UIThread.Post(() => ApplySnapshot(operations));
    }

    private void OnOperation(OperationItem operation)
    {
        Dispatcher.UIThread.Post(() => ApplyOperation(operation));
    }

    private void OnRealtimePendingCount(int count)
    {
        Dispatcher.UIThread.Post(() => PendingCount = count);
    }

    private void ApplySnapshot(IReadOnlyList<OperationItem> operations)
    {
        _items.Clear();
        foreach (var operation in operations
                     .Where(item => item.Status == "pending")
                     .OrderBy(item => item.CreatedAt))
        {
            _items.Add(CreateItem(operation));
        }
        PendingCount = _items.Count;
        IsEmpty = _items.Count == 0;
        ErrorMessage = "";
    }

    private void ApplyOperation(OperationItem operation)
    {
        var index = -1;
        for (var i = 0; i < _items.Count; i++)
        {
            if (_items[i].Id == operation.Id)
            {
                index = i;
                break;
            }
        }
        if (operation.Status != "pending")
        {
            if (index >= 0)
            {
                _items.RemoveAt(index);
            }
        }
        else if (index >= 0)
        {
            _items[index] = CreateItem(operation);
        }
        else
        {
            var target = 0;
            while (target < _items.Count && _items[target].CreatedAt <= operation.CreatedAt)
            {
                target++;
            }
            _items.Insert(target, CreateItem(operation));
        }
        PendingCount = _items.Count;
        IsEmpty = _items.Count == 0;
    }

    private ApprovalItemViewModel CreateItem(OperationItem operation)
    {
        var deviceName = _deviceNames.TryGetValue(operation.DeviceId, out var name)
            ? name
            : "未知设备";
        var capabilityName = _capabilityNames.TryGetValue(operation.CapabilityKey, out var capName)
            ? capName
            : operation.CapabilityKey;
        return new ApprovalItemViewModel(
            operation,
            deviceName,
            capabilityName,
            ApproveAsync,
            RejectAsync);
    }

    [RelayCommand]
    private async Task RefreshAsync()
    {
        await LoadAsync();
    }

    private async Task LoadAsync()
    {
        if (_api is null || IsLoading)
        {
            return;
        }
        IsLoading = true;
        try
        {
            var operationsTask = _api.ListOperationsAsync();
            var devicesTask = _api.ListDevicesAsync();
            var capabilitiesTask = _api.ListCapabilitiesAsync();
            await Task.WhenAll(operationsTask, devicesTask, capabilitiesTask);
            var operations = await operationsTask;
            var devices = await devicesTask;
            var capabilities = await capabilitiesTask;

            _deviceNames = devices
                .Where(device => !string.IsNullOrWhiteSpace(device.Id))
                .GroupBy(device => device.Id)
                .ToDictionary(group => group.Key, group => group.First().Name);
            _capabilityNames = capabilities
                .Where(capability => !string.IsNullOrWhiteSpace(capability.Key))
                .GroupBy(capability => capability.Key)
                .ToDictionary(group => group.Key, group => group.First().Name);

            ApplySnapshot(operations);
        }
        catch (ApiException exception) when (exception.StatusCode == 401)
        {
            // MainViewModel handles the expired-session transition.
        }
        catch (ApiException exception)
        {
            ErrorMessage = exception.Message;
        }
        catch (Exception exception)
        {
            ErrorMessage = $"无法刷新待审批：{exception.Message}";
        }
        finally
        {
            IsLoading = false;
        }
    }

    private async Task ApproveAsync(ApprovalItemViewModel item)
    {
        if (_api is null)
        {
            return;
        }
        Message = "";
        ErrorMessage = "";
        try
        {
            var updated = await _api.ApproveAsync(item.Id, "single", "Android 同意一次");
            Message = $"已同意：{item.CapabilityName}（单次）";
            ApplyOperation(updated);
        }
        catch (ApiException exception) when (exception.StatusCode == 401)
        {
            // MainViewModel handles the expired-session transition.
        }
        catch (ApiException exception)
        {
            ErrorMessage = exception.Message;
        }
        catch (Exception exception)
        {
            ErrorMessage = $"操作失败：{exception.Message}";
        }
    }

    private async Task RejectAsync(ApprovalItemViewModel item)
    {
        if (_api is null)
        {
            return;
        }
        Message = "";
        ErrorMessage = "";
        try
        {
            var updated = await _api.RejectAsync(item.Id, "Android 拒绝");
            Message = $"已拒绝：{item.CapabilityName}";
            ApplyOperation(updated);
        }
        catch (ApiException exception) when (exception.StatusCode == 401)
        {
            // MainViewModel handles the expired-session transition.
        }
        catch (ApiException exception)
        {
            ErrorMessage = exception.Message;
        }
        catch (Exception exception)
        {
            ErrorMessage = $"操作失败：{exception.Message}";
        }
    }
}
