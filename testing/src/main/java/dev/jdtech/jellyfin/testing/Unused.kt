package dev.jdtech.jellyfin.testing

import java.lang.reflect.Proxy

/**
 * Fails the test when anything of [T] is used. Fakes can delegate to it, so that they only have to
 * implement what is needed: `object : Repository by unused() { … }`
 */
inline fun <reified T : Any> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        throw AssertionError("${T::class.java.simpleName}.${method.name} should not be used")
    } as T
