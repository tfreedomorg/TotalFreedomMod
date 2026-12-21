package me.totalfreedom.api.framework;

import java.util.Optional;

import me.totalfreedom.api.service.Service;

/**
 * Looks up TFM's running services. Registering, starting, and stopping them is left to the plugin.
 */
public interface IServiceManager
{
    /**
     * @return The service registered as {@code serviceClass}, or empty if there is none.
     */
    <S extends Service> Optional<S> get(Class<S> serviceClass);

    /**
     * @return The service registered as {@code serviceClass}.
     * @throws IllegalStateException if it is not registered.
     */
    <S extends Service> S require(Class<S> serviceClass);
}
