package com.fileapex.di

/** The base of every test that opens [newTestDatabase]: Android needs a simulated system around it, the others need nothing. */
expect abstract class PlatformDatabaseTest()
