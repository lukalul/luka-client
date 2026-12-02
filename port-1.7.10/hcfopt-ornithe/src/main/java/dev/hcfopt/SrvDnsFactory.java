package dev.hcfopt;

import java.util.Hashtable;
import java.util.ServiceLoader;
import javax.naming.Context;
import javax.naming.NamingException;
import javax.naming.NoInitialContextException;
import javax.naming.spi.InitialContextFactory;

/**
 * Java's DNS client, handed out through a public class of our own (2026-12-01). Mojang's server blocklist ("patchy",
 * bundled in com.mojang:netty 1.8.8 and Ornithe's log4j-patch on 1.7.10 and 1.8.9) installs its own context factory
 * builder after the first server connection, and that builder creates the factory named in the lookup by reflection. On
 * Java 9+ it may not touch com.sun.jndi.dns (a package jdk.naming.dns does not export), so on Java 25 every SRV lookup
 * after the first server ping failed and the game pinged the bare domain (the website). This class it can create; the
 * real DNS factory comes from Java's service loader, which the module system allows.
 */
public final class SrvDnsFactory implements InitialContextFactory {
    private static volatile InitialContextFactory dns;

    public SrvDnsFactory() {
    }

    @Override
    public Context getInitialContext(Hashtable<?, ?> environment) throws NamingException {
        InitialContextFactory factory = dns;
        if (factory == null) {
            for (InitialContextFactory candidate : ServiceLoader.load(InitialContextFactory.class, ClassLoader.getSystemClassLoader())) {
                if ("com.sun.jndi.dns.DnsContextFactory".equals(candidate.getClass().getName())) {
                    factory = candidate;
                    break;
                }
            }
            if (factory == null) throw new NoInitialContextException("Java's DNS client (jdk.naming.dns) is not in this runtime");
            dns = factory;
        }
        return factory.getInitialContext(environment);
    }
}
