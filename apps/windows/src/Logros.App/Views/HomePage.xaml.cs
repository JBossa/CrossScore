// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/parts/.
using System.ComponentModel;
using Logros.App.Navigation;
using Logros.Core.Ffi;
using Logros.Presentation.Home;
using Logros.Presentation.Navigation;
using Logros.Presentation.Shell;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;

namespace Logros.App.Views;

public sealed partial class HomePage : Page, IDisposable
{
    private PageVisit? _visita;
    private HomeViewModel? _modelo;
    private HomeUi? _estado;
    private bool _actualizandoDestacado;

    public HomePage() => InitializeComponent();

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        _visita = (PageVisit)e.Parameter;
        _modelo = _visita.Services.CreateHome();
        _modelo.PropertyChanged += CambióElModelo;
        Actualizar();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_modelo is not { } modelo)
            return;

        _modelo = null;
        _visita = null;
        _estado = null;
        modelo.PropertyChanged -= CambióElModelo;
        modelo.Dispose();
    }

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(HomeViewModel.State))
            Actualizar();
    }

    private void Actualizar()
    {
        if (_modelo?.State is not { } estado)
            return;

        _actualizandoDestacado = true;
        try
        {
            if (_estado is null || !_estado.Featured.SequenceEqual(estado.Featured))
                Destacados.ItemsSource = estado.Featured;
            Destacados.SelectedIndex = estado.Featured.Count > 0 ? estado.FeaturedIndex : -1;
        }
        finally
        {
            _actualizandoDestacado = false;
        }

        DestacadoAnterior.IsEnabled = estado.FeaturedIndex > 0;
        DestacadoSiguiente.IsEnabled = estado.FeaturedIndex < estado.Featured.Count - 1;
        var anterior = _estado;
        _estado = estado;
        if (anterior is not null && (anterior with { FeaturedIndex = estado.FeaturedIndex }) == estado)
            return;

        Vincular.IsOpen = estado.Platforms.Count == 0;
        Vincular.Visibility = Mostrar(Vincular.IsOpen);
        Resumen.Visibility = Mostrar(!Vincular.IsOpen);
        Destacados.Visibility = Mostrar(estado.Featured.Count > 0);
        ControlesDelDestacado.Visibility = Mostrar(estado.Featured.Count > 1);
        Saludo.Text = estado.Greeting ?? "";
        Estado.Text = estado.StatusText;
        Media.Percent = estado.Kpis.MeanPercent ?? double.NaN;
        Platinos.Text = estado.Kpis.PlatinumOrFull;
        Completados.Text = estado.Kpis.Completed;
        Logros.Text = estado.Kpis.TotalUnlocks;
        Semanas.SetCounts(estado.WeeklyActivity);

        Alertas.ItemsSource = estado.Alerts;
        Alertas.Visibility = Mostrar(estado.Alerts.Count > 0);
        SecciónRecientes.Visibility = Mostrar(estado.Recent.Count > 0);
        Recientes.ItemsSource = estado.Recent;
        SecciónActividad.Visibility = Mostrar(estado.Activity.Count > 0);
        Actividad.ItemsSource = estado.Activity;
        Plataformas.ItemsSource = estado.Platforms;
        Objetivo.Tag = estado.NextGoal;
        Objetivo.Visibility = Mostrar(estado.NextGoal is not null);
        SinObjetivo.Visibility = Mostrar(estado.NextGoal is null);
        PortadaObjetivo.Url = estado.NextGoal?.PortraitUrl;
        TextoObjetivo.Text = estado.NextGoal?.Text ?? "";
        ProgresoObjetivo.Value = estado.NextGoal?.Fraction ?? 0;
    }

    private void AlCambiarDestacado(object sender, SelectionChangedEventArgs args)
    {
        if (!_actualizandoDestacado && Destacados.SelectedIndex >= 0 && _modelo is { } modelo)
            modelo.StepFeatured(Destacados.SelectedIndex - modelo.FeaturedIndex);
    }

    private void AlRetrocederDestacado(object sender, RoutedEventArgs args) => _modelo?.StepFeatured(-1);

    private void AlAvanzarDestacado(object sender, RoutedEventArgs args) => _modelo?.StepFeatured(1);

    private void AlAbrirJuego(object sender, RoutedEventArgs args)
    {
        var clave = (sender as FrameworkElement)?.Tag switch
        {
            FeaturedUi destacado => destacado.Key,
            RecentTileUi reciente => reciente.Key,
            ActivityRowUi actividad => actividad.Key,
            NextGoalUi objetivo => objetivo.Key,
            _ => null,
        };
        if (clave is not null)
            _visita?.Navigator.Push(new Dest.GameDetail(clave));
    }

    private void AlAbrirPerfil(object sender, RoutedEventArgs args)
    {
        if (_visita?.Navigator is not { } navegador || ((FrameworkElement)sender).Tag is not Platform plataforma)
            return;

        var perfil = new Dest.Profile(plataforma);
        if (navegador.StackOf(Section.Profiles).FirstOrDefault() == perfil)
            navegador.SelectSection(Section.Profiles, () => perfil);
        else
            navegador.SwitchTo(perfil);
    }

    private void AlAbrirAjustes(object sender, RoutedEventArgs args) => _visita?.Navigator.SwitchTo(new Dest.Settings());

    private void AlAbrirCuentas(object sender, RoutedEventArgs args) => _visita?.OpenAccounts();

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;
}
