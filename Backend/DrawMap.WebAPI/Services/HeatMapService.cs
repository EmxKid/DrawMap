using DrawMap.Domain;
using DrawMap.Repositories;
using DrawMap.WebAPI.DTO;

namespace DrawMap.WebAPI.Services;

public class HeatMapService : IHeatMapService
{
    private readonly ILocationRepositories _locationRepositories;

    public HeatMapService(ILocationRepositories locationRepositories)
    {
        _locationRepositories = locationRepositories;
    }
    
    public Task<List<HeatMap>> GetHeatMap(CancellationToken cancellationToken)
    {
        var locations = _locationRepositories.GetLocations();
        
        const double tolerance = 0.0001;
        
        var groupedLocations = new Dictionary<(double Latitude, double Longitude), int>();
        
        foreach (var location in locations)
        {
            var roundedLat = Math.Round(location.Latitude / tolerance) * tolerance;
            var roundedLon = Math.Round(location.Longitude / tolerance) * tolerance;
            
            var key = (roundedLat, roundedLon);
            
            if (!groupedLocations.TryAdd(key, 1))
            {
                groupedLocations[key]++;
            }
        }
        
        // Подсчитываем общее количество локаций
        var totalLocations = groupedLocations.Sum(kvp => kvp.Value);
        
        var heatMaps = groupedLocations.Select(kvp => new HeatMap
        {
            Location = new LocationDto
            {
                Latitude = kvp.Key.Latitude,
                Longitude = kvp.Key.Longitude
            },
            // Рассчитываем процент от общего количества локаций
            VisitFrequency = totalLocations > 0 ? (float)kvp.Value / totalLocations * 100 : 0
        }).ToList();
        
        return Task.FromResult(heatMaps);
    }
}
