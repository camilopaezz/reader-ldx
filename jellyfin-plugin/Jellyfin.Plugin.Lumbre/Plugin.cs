using MediaBrowser.Common.Configuration;
using MediaBrowser.Common.Plugins;
using MediaBrowser.Controller;
using MediaBrowser.Controller.Plugins;
using MediaBrowser.Model.Plugins;
using MediaBrowser.Model.Serialization;
using Microsoft.Extensions.DependencyInjection;

namespace Jellyfin.Plugin.Lumbre;

/// <summary>Keeps the reading position of the Lumbre reader app, which Jellyfin alone stores only as a percentage.</summary>
public class Plugin(IApplicationPaths paths, IXmlSerializer xml) : BasePlugin<BasePluginConfiguration>(paths, xml)
{
    public override string Name => "Lumbre Sync";

    public override string Description => "Syncs reading positions between devices running Lumbre, and with Jellyfin's own reader.";

    public override Guid Id => Guid.Parse("a0f5c1de-3c0b-4f0e-9a55-7d0c6f1b2e84");
}

public class ServiceRegistrator : IPluginServiceRegistrator
{
    public void RegisterServices(IServiceCollection services, IServerApplicationHost host)
    {
        services.AddSingleton(p => new ProgressStore(Path.Combine(p.GetRequiredService<IApplicationPaths>().DataPath, "lumbre", "progress")));
        services.AddSingleton<ProgressService>();
    }
}
