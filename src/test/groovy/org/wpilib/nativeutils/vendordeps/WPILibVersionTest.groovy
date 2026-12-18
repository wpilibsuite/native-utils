package org.wpilib.nativeutils.vendordeps

import spock.lang.Specification

class WPILibVersionTest extends Specification {
    def "three and four part versions compare by their first three parts"() {
        expect:
        WPILibVersion.parse(threePart) == WPILibVersion.parse(fourPart)

        where:
        threePart   | fourPart
        '2027.1-1'  | '2027.1-1.0'
        '2027.1-1'  | '2027.1-1.9'
        '2027.10-1' | '2027.10-1.0'
        '2027.01-1' | '2027.1-1.0'
    }

    def "prerelease qualifiers do not affect compatibility"() {
        expect:
        WPILibVersion.parse("2027.1-1.0-${qualifier}") == WPILibVersion.parse('2027.1-1')
        WPILibVersion.parse("2027.1-1-${qualifier}") == WPILibVersion.parse('2027.1-1.0')

        where:
        qualifier << ['alpha', 'beta', 'rc']
    }

    def "differences in the first three parts are detected"() {
        expect:
        WPILibVersion.parse(a) != WPILibVersion.parse(b)

        where:
        a          | b
        '2027.1-1' | '2028.1-1'
        '2027.1-1' | '2027.2-1'
        '2027.1-1' | '2027.1-2'
        '2027.1-1' | '2027.1-2.0-beta'
    }

    def "malformed versions are rejected"() {
        when:
        WPILibVersion.parse(value)

        then:
        thrown(InvalidWPILibVersionException)

        where:
        value << ['', '2027', '2027.1', '2027.1-', '2027.1-1.', '2027.a-1.0',
                  ' 2027.1-1.0', '2027.1-1.0 ', '2027.1-1.0.2', '-1.1-1.0', null,
                  '2027.1-1.0-beta-1', '2027.1-1.0-rc1', '2027.1-1.0-Alpha',
                  '2027.1-1.0-gamma', '2027.1-1.0-beta-', '2027.1-1.0-alpha-rc']
    }

    def "old YEAR.MAJOR.MINOR scheme is rejected"() {
        when:
        WPILibVersion.parse(value)

        then:
        thrown(InvalidWPILibVersionException)

        where:
        value << [
                '2027.1.0',
                '2027.1.0-alpha-1',
                '2027.1.0-beta-2',
                '2027.1.0-rc-3',
        ]
    }
}
