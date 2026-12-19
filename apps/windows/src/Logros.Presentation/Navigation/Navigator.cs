// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/nav/Navigator.kt.
using Logros.Presentation.Shell;

namespace Logros.Presentation.Navigation;

/// <summary>Conserva una pila de destinos por sección.</summary>
public sealed class Navigator
{
    private readonly Dictionary<Section, List<Dest>> _pilas = [];

    public Navigator(Dest? start = null)
    {
        var raíz = start ?? new Dest.Home();
        Section = SectionOf(raíz);
        _pilas[Section] = [raíz];
    }

    public event Action? Changed;
    public Section Section { get; private set; }
    public Dest Current => Pila[^1];
    public bool CanGoBack => Pila.Count > 1;
    private List<Dest> Pila => _pilas[Section];

    public static Section SectionOf(Dest root) => root switch
    {
        Dest.Home => Section.Home,
        Dest.Games or Dest.GameDetail => Section.Games,
        Dest.HallOfFame => Section.HallOfFame,
        Dest.Backlog => Section.Backlog,
        Dest.TierLists or Dest.TierListEditor => Section.TierLists,
        Dest.Stats => Section.Stats,
        Dest.Profile or Dest.PlatformGames => Section.Profiles,
        Dest.Settings or Dest.LinkRa or Dest.LinkSteam or Dest.LinkPsn or Dest.LinkXbox => Section.Settings,
        _ => throw new ArgumentOutOfRangeException(nameof(root)),
    };

    public void Push(Dest destino)
    {
        Pila.Add(destino);
        Changed?.Invoke();
    }

    public bool Back()
    {
        if (!CanGoBack)
            return false;

        Pila.RemoveAt(Pila.Count - 1);
        Changed?.Invoke();
        return true;
    }

    public void ReplaceTop(Dest destino)
    {
        if (Current == destino)
            return;

        Pila[^1] = destino;
        Changed?.Invoke();
    }

    public void SwitchTo(Dest destino)
    {
        var sección = SectionOf(destino);
        if (sección != Section)
            DescartarVinculación();

        Section = sección;
        _pilas[Section] = [destino];
        Changed?.Invoke();
    }

    public bool SelectSection(Section sección, Func<Dest?> raíz)
    {
        if (sección == Section)
            return false;

        if (!_pilas.ContainsKey(sección))
        {
            if (raíz() is not { } destino)
                return false;
            _pilas[sección] = [destino];
        }

        DescartarVinculación();
        Section = sección;
        Changed?.Invoke();
        return true;
    }

    public void Prune(Func<Dest, bool> stale)
    {
        var destino = Current;
        var puedeVolver = CanGoBack;
        foreach (var (sección, pila) in _pilas)
        {
            if (sección != Section && stale(pila[0]))
            {
                _pilas.Remove(sección);
                continue;
            }

            for (var i = pila.Count - 1; i > 0; i--)
            {
                if (stale(pila[i]))
                    pila.RemoveAt(i);
            }
        }

        if (Current != destino || CanGoBack != puedeVolver)
            Changed?.Invoke();
    }

    public void ResetSection(Section sección)
    {
        if (sección != Section)
            _pilas.Remove(sección);
    }

    public IReadOnlyList<Dest> StackOf(Section sección) =>
        _pilas.TryGetValue(sección, out var pila) ? pila.ToArray() : [];

    private void DescartarVinculación()
    {
        while (CanGoBack && Current.IsLink)
            Pila.RemoveAt(Pila.Count - 1);
    }
}
