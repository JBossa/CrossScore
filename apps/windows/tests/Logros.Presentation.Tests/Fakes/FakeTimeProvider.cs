namespace Logros.Presentation.Tests.Fakes;

internal sealed class FakeTimeProvider : TimeProvider
{
    private readonly Lock _cerrojo = new();
    private readonly List<Temporizador> _temporizadores = [];
    private DateTimeOffset _ahora = DateTimeOffset.UnixEpoch;

    public override long TimestampFrequency => TimeSpan.TicksPerSecond;

    public override long GetTimestamp() => GetUtcNow().UtcTicks;

    public override DateTimeOffset GetUtcNow()
    {
        lock (_cerrojo)
            return _ahora;
    }

    public override ITimer CreateTimer(TimerCallback callback, object? state, TimeSpan dueTime, TimeSpan period)
    {
        lock (_cerrojo)
        {
            var temporizador = new Temporizador(this, callback, state);
            _temporizadores.Add(temporizador);
            temporizador.Change(dueTime, period);
            return temporizador;
        }
    }

    public bool HasTimerDueIn(TimeSpan intervalo)
    {
        lock (_cerrojo)
            return _temporizadores.Any(temporizador => temporizador.Vence == _ahora + intervalo);
    }

    public void Advance(TimeSpan tiempo)
    {
        DateTimeOffset destino;
        lock (_cerrojo)
            destino = _ahora + tiempo;

        while (true)
        {
            Temporizador próximo;
            lock (_cerrojo)
            {
                var pendiente = _temporizadores.Where(t => t.Vence <= destino).MinBy(t => t.Vence);
                if (pendiente is null)
                {
                    _ahora = destino;
                    return;
                }

                próximo = pendiente;
                _ahora = próximo.Vence!.Value;
                próximo.Programar(próximo.Periodo);
            }
            próximo.Disparar();
        }
    }

    private sealed class Temporizador(FakeTimeProvider reloj, TimerCallback acción, object? estado) : ITimer
    {
        public DateTimeOffset? Vence { get; private set; }
        public TimeSpan Periodo { get; private set; }
        private bool _cerrado;

        public void Programar(TimeSpan en) => Vence = en < TimeSpan.Zero ? null : reloj._ahora + en;
        public void Disparar() => acción(estado);

        public bool Change(TimeSpan dueTime, TimeSpan period)
        {
            lock (reloj._cerrojo)
            {
                if (_cerrado)
                    return false;
                Periodo = period == TimeSpan.Zero ? Timeout.InfiniteTimeSpan : period;
                Programar(dueTime);
                return true;
            }
        }

        public void Dispose()
        {
            lock (reloj._cerrojo)
            {
                _cerrado = true;
                reloj._temporizadores.Remove(this);
            }
        }

        public ValueTask DisposeAsync()
        {
            Dispose();
            return ValueTask.CompletedTask;
        }
    }
}
