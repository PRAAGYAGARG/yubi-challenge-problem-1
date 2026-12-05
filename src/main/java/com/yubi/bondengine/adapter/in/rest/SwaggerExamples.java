package com.yubi.bondengine.adapter.in.rest;

/**
 * Valid golden-case OpenAPI request examples for interactive Swagger Try-it-out execution.
 */
public final class SwaggerExamples {

    private SwaggerExamples() {
    }

    public static final String G1_YIELD_PRICE_REQ = """
            {
              "termSheet": {
                "instrumentId": "EXCEL-PARITY-1",
                "type": "FIXED",
                "currency": "USD",
                "faceValue": "100",
                "issueDate": "2007-11-15",
                "maturityDate": "2017-11-15",
                "couponFrequency": "SEMI_ANNUAL",
                "couponRates": [
                  {
                    "effectiveFrom": "2007-11-15",
                    "rate": "0.0575"
                  }
                ],
                "dayCount": "THIRTY_360_US",
                "businessDayConvention": "UNADJUSTED",
                "calendarId": "WEEKENDS",
                "endOfMonth": false,
                "stubRule": "NONE",
                "redemptionPercent": "100",
                "couponRounding": "NONE"
              },
              "settlementDate": "2008-02-15",
              "compoundingFrequency": 2,
              "pricing": {
                "mode": "YIELD",
                "yield": "0.065"
              },
              "options": {
                "tier": "EXACT",
                "oracle": "ALWAYS",
                "includeTrace": true,
                "includeCashflows": true
              }
            }""";

    public static final String G1_CLEAN_PRICE_REQ = """
            {
              "termSheet": {
                "instrumentId": "EXCEL-PARITY-1",
                "type": "FIXED",
                "currency": "USD",
                "faceValue": "100",
                "issueDate": "2007-11-15",
                "maturityDate": "2017-11-15",
                "couponFrequency": "SEMI_ANNUAL",
                "couponRates": [
                  {
                    "effectiveFrom": "2007-11-15",
                    "rate": "0.0575"
                  }
                ],
                "dayCount": "THIRTY_360_US",
                "businessDayConvention": "UNADJUSTED",
                "calendarId": "WEEKENDS",
                "endOfMonth": false,
                "stubRule": "NONE",
                "redemptionPercent": "100",
                "couponRounding": "NONE"
              },
              "settlementDate": "2008-02-15",
              "compoundingFrequency": 2,
              "pricing": {
                "mode": "CLEAN_PRICE",
                "cleanPrice": "94.6343616213"
              },
              "options": {
                "tier": "EXACT",
                "oracle": "ALWAYS",
                "includeTrace": true,
                "includeCashflows": false
              }
            }""";

    public static final String G5_AMORTIZING_PRICE_REQ = """
            {
              "termSheet": {
                "instrumentId": "G5",
                "type": "AMORTIZING",
                "currency": "USD",
                "faceValue": "100",
                "issueDate": "2020-01-15",
                "maturityDate": "2023-01-15",
                "couponFrequency": "ANNUAL",
                "couponRates": [
                  {
                    "effectiveFrom": "2020-01-15",
                    "rate": "0.09"
                  }
                ],
                "dayCount": "THIRTY_360_US",
                "businessDayConvention": "UNADJUSTED",
                "calendarId": "WEEKENDS",
                "endOfMonth": false,
                "stubRule": "NONE",
                "amortization": [
                  {
                    "date": "2021-01-15",
                    "principalFraction": "0.4"
                  },
                  {
                    "date": "2022-01-15",
                    "principalFraction": "0.3"
                  }
                ],
                "redemptionPercent": "100",
                "couponRounding": "NONE"
              },
              "settlementDate": "2020-01-15",
              "compoundingFrequency": 1,
              "pricing": {
                "mode": "YIELD",
                "yield": "0.10"
              },
              "options": {
                "tier": "EXACT",
                "oracle": "ALWAYS",
                "includeTrace": false,
                "includeCashflows": true
              }
            }""";

    public static final String G5_SCHEDULE_REQ = """
            {
              "termSheet": {
                "instrumentId": "G5",
                "type": "AMORTIZING",
                "currency": "USD",
                "faceValue": "100",
                "issueDate": "2020-01-15",
                "maturityDate": "2023-01-15",
                "couponFrequency": "ANNUAL",
                "couponRates": [
                  {
                    "effectiveFrom": "2020-01-15",
                    "rate": "0.09"
                  }
                ],
                "dayCount": "THIRTY_360_US",
                "businessDayConvention": "UNADJUSTED",
                "calendarId": "WEEKENDS",
                "endOfMonth": false,
                "stubRule": "NONE",
                "amortization": [
                  {
                    "date": "2021-01-15",
                    "principalFraction": "0.4"
                  },
                  {
                    "date": "2022-01-15",
                    "principalFraction": "0.3"
                  }
                ],
                "redemptionPercent": "100",
                "couponRounding": "NONE"
              },
              "settlementDate": "2020-01-15"
            }""";

    public static final String G1_SCHEDULE_REQ = """
            {
              "termSheet": {
                "instrumentId": "EXCEL-PARITY-1",
                "type": "FIXED",
                "currency": "USD",
                "faceValue": "100",
                "issueDate": "2007-11-15",
                "maturityDate": "2017-11-15",
                "couponFrequency": "SEMI_ANNUAL",
                "couponRates": [
                  {
                    "effectiveFrom": "2007-11-15",
                    "rate": "0.0575"
                  }
                ],
                "dayCount": "THIRTY_360_US",
                "businessDayConvention": "UNADJUSTED",
                "calendarId": "WEEKENDS",
                "endOfMonth": false,
                "stubRule": "NONE",
                "redemptionPercent": "100",
                "couponRounding": "NONE"
              },
              "settlementDate": "2008-02-15"
            }""";

    public static final String G1_BATCH_REQ = """
            {
              "items": [
                {
                  "termSheet": {
                    "instrumentId": "EXCEL-PARITY-1",
                    "type": "FIXED",
                    "currency": "USD",
                    "faceValue": "100",
                    "issueDate": "2007-11-15",
                    "maturityDate": "2017-11-15",
                    "couponFrequency": "SEMI_ANNUAL",
                    "couponRates": [
                      {
                        "effectiveFrom": "2007-11-15",
                        "rate": "0.0575"
                      }
                    ],
                    "dayCount": "THIRTY_360_US",
                    "businessDayConvention": "UNADJUSTED",
                    "calendarId": "WEEKENDS",
                    "endOfMonth": false,
                    "stubRule": "NONE",
                    "redemptionPercent": "100",
                    "couponRounding": "NONE"
                  },
                  "settlementDate": "2008-02-15",
                  "compoundingFrequency": 2,
                  "pricing": {
                    "mode": "YIELD",
                    "yield": "0.065"
                  }
                },
                {
                  "termSheet": {
                    "instrumentId": "EXCEL-PARITY-1",
                    "type": "FIXED",
                    "currency": "USD",
                    "faceValue": "100",
                    "issueDate": "2007-11-15",
                    "maturityDate": "2017-11-15",
                    "couponFrequency": "SEMI_ANNUAL",
                    "couponRates": [
                      {
                        "effectiveFrom": "2007-11-15",
                        "rate": "0.0575"
                      }
                    ],
                    "dayCount": "THIRTY_360_US",
                    "businessDayConvention": "UNADJUSTED",
                    "calendarId": "WEEKENDS",
                    "endOfMonth": false,
                    "stubRule": "NONE",
                    "redemptionPercent": "100",
                    "couponRounding": "NONE"
                  },
                  "settlementDate": "2008-02-15",
                  "compoundingFrequency": 2,
                  "pricing": {
                    "mode": "CLEAN_PRICE",
                    "cleanPrice": "94.6343616213"
                  }
                }
              ]
            }""";

    public static final String REPLAY_BY_HASH_REQ = """
            {
              "inputHash": "624d9a1749758fb5dd72dcb91cf1818edaac79dddf5739c26c700f5fe3178145"
            }""";

    public static final String REPLAY_BY_TRACE_REQ = """
            {
              "trace": {"engineVersion":"1.0.0","inputHash":"624d9a1749758fb5dd72dcb91cf1818edaac79dddf5739c26c700f5fe3178145","normalisedRequest":{"compoundingFrequency":2,"options":{"includeCashflows":true,"oracle":"ALWAYS","tier":"EXACT"},"pricing":{"mode":"YIELD","yield":"0.065"},"settlementDate":"2008-02-15","termSheet":{"amortization":[],"businessDayConvention":"UNADJUSTED","calendarId":"WEEKENDS","couponFrequency":"SEMI_ANNUAL","couponRates":[{"effectiveFrom":"2007-11-15","rate":"0.0575"}],"couponRounding":"NONE","currency":"USD","dayCount":"THIRTY_360_US","endOfMonth":false,"faceValue":"100","instrumentId":"EXCEL-PARITY-1","issueDate":"2007-11-15","maturityDate":"2017-11-15","redemptionPercent":"100","stubRule":"NONE","type":"FIXED"}},"numericPolicy":{"agreeYieldTol":"0.000000001","brentXTol":"0.0000000000001","couponRounding":"NONE","dfScale":16,"oracleSampleRate":"0.1","precision":34,"priceScale":10,"priceTol":"0.000000000001","residualTol":"0.00000001","riskScale":10,"rounding":"HALF_EVEN","tier":"EXACT","yHi":"10","yLo":"-0.5","yieldScale":12,"yieldTol":"0.000000000001"},"outputHash":"7634292f64217948ef2efa03f748bc8b9ac5e570a08167c7c7d9750f85ca7464","stages":{"aggregates":{"accruedInterest":"1.4375","cleanPrice":"94.6343616213","dirtyPrice":"96.0718616213","dirtyValue":"96.0718616213220986","outstandingAtSettlement":"100"},"flows":[{"discountFactor":"0.9841356626102458","index":1,"presentValue":"2.8293900300044566","tau":"0.5"},{"discountFactor":"0.9531580267411581","index":2,"presentValue":"2.7403293268808296","tau":"1.5"},{"discountFactor":"0.9231554738413154","index":3,"presentValue":"2.6540719872937817","tau":"2.5"},{"discountFactor":"0.8940973112264556","index":4,"presentValue":"2.5705297697760598","tau":"3.5"},{"discountFactor":"0.865953812325865","index":5,"presentValue":"2.4896172104368618","tau":"4.5"},{"discountFactor":"0.8386961862720242","index":6,"presentValue":"2.4112515355320695","tau":"5.5"},{"discountFactor":"0.812296548447481","index":7,"presentValue":"2.335352576786508","tau":"6.5"},{"discountFactor":"0.7867278919588194","index":8,"presentValue":"2.2618426893816058","tau":"7.5"},{"discountFactor":"0.7619640600085418","index":9,"presentValue":"2.1906466725245577","tau":"8.5"},{"discountFactor":"0.7379797191366022","index":10,"presentValue":"2.1216916925177314","tau":"9.5"},{"discountFactor":"0.7147503333042152","index":11,"presentValue":"2.0549072082496188","tau":"10.5"},{"discountFactor":"0.6922521387934288","index":12,"presentValue":"1.9902248990311078","tau":"11.5"},{"discountFactor":"0.6704621198967833","index":13,"presentValue":"1.9275785947032521","tau":"12.5"},{"discountFactor":"0.6493579853721873","index":14,"presentValue":"1.8669042079450384","tau":"13.5"},{"discountFactor":"0.6289181456389223","index":15,"presentValue":"1.8081396687119016","tau":"14.5"},{"discountFactor":"0.6091216906914502","index":16,"presentValue":"1.7512248607379192","tau":"15.5"},{"discountFactor":"0.5899483687084263","index":17,"presentValue":"1.6961015600367256","tau":"16.5"},{"discountFactor":"0.5713785653350376","index":18,"presentValue":"1.642713375338233","tau":"17.5"},{"discountFactor":"0.5533932836174698","index":19,"presentValue":"1.5910056904002257","tau":"18.5"},{"discountFactor":"0.535974124568978","index":20,"presentValue":"55.1383380650336143","tau":"19.5"}],"remaining":{"firstRemainingIndex":1,"m":2,"w":"0.5"},"risk":{"convexity":"64.8977445731","dv01":"0.0690087643","macaulayDuration":"7.4164846964","modifiedDuration":"7.1830360255"},"schedule":[{"accrualEnd":"2008-05-15","accrualStart":"2007-11-15","couponAmount":"2.875","dcf":"0.5","index":1,"outstandingStart":"100","paymentDate":"2008-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2008-11-15","accrualStart":"2008-05-15","couponAmount":"2.875","dcf":"0.5","index":2,"outstandingStart":"100","paymentDate":"2008-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2009-05-15","accrualStart":"2008-11-15","couponAmount":"2.875","dcf":"0.5","index":3,"outstandingStart":"100","paymentDate":"2009-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2009-11-15","accrualStart":"2009-05-15","couponAmount":"2.875","dcf":"0.5","index":4,"outstandingStart":"100","paymentDate":"2009-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2010-05-15","accrualStart":"2009-11-15","couponAmount":"2.875","dcf":"0.5","index":5,"outstandingStart":"100","paymentDate":"2010-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2010-11-15","accrualStart":"2010-05-15","couponAmount":"2.875","dcf":"0.5","index":6,"outstandingStart":"100","paymentDate":"2010-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2011-05-15","accrualStart":"2010-11-15","couponAmount":"2.875","dcf":"0.5","index":7,"outstandingStart":"100","paymentDate":"2011-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2011-11-15","accrualStart":"2011-05-15","couponAmount":"2.875","dcf":"0.5","index":8,"outstandingStart":"100","paymentDate":"2011-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2012-05-15","accrualStart":"2011-11-15","couponAmount":"2.875","dcf":"0.5","index":9,"outstandingStart":"100","paymentDate":"2012-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2012-11-15","accrualStart":"2012-05-15","couponAmount":"2.875","dcf":"0.5","index":10,"outstandingStart":"100","paymentDate":"2012-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2013-05-15","accrualStart":"2012-11-15","couponAmount":"2.875","dcf":"0.5","index":11,"outstandingStart":"100","paymentDate":"2013-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2013-11-15","accrualStart":"2013-05-15","couponAmount":"2.875","dcf":"0.5","index":12,"outstandingStart":"100","paymentDate":"2013-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2014-05-15","accrualStart":"2013-11-15","couponAmount":"2.875","dcf":"0.5","index":13,"outstandingStart":"100","paymentDate":"2014-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2014-11-15","accrualStart":"2014-05-15","couponAmount":"2.875","dcf":"0.5","index":14,"outstandingStart":"100","paymentDate":"2014-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2015-05-15","accrualStart":"2014-11-15","couponAmount":"2.875","dcf":"0.5","index":15,"outstandingStart":"100","paymentDate":"2015-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2015-11-15","accrualStart":"2015-05-15","couponAmount":"2.875","dcf":"0.5","index":16,"outstandingStart":"100","paymentDate":"2015-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2016-05-15","accrualStart":"2015-11-15","couponAmount":"2.875","dcf":"0.5","index":17,"outstandingStart":"100","paymentDate":"2016-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2016-11-15","accrualStart":"2016-05-15","couponAmount":"2.875","dcf":"0.5","index":18,"outstandingStart":"100","paymentDate":"2016-11-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2017-05-15","accrualStart":"2016-11-15","couponAmount":"2.875","dcf":"0.5","index":19,"outstandingStart":"100","paymentDate":"2017-05-15","principalAmount":"0","rate":"0.0575","totalCashflow":"2.875"},{"accrualEnd":"2017-11-15","accrualStart":"2017-05-15","couponAmount":"2.875","dcf":"0.5","index":20,"outstandingStart":"100","paymentDate":"2017-11-15","principalAmount":"100","rate":"0.0575","totalCashflow":"102.875"}]}}
            }""";

    public static final String ELASTICITY_REQ = """
            {
              "observations": [
                {"price": "98", "quantity": "1062482"},
                {"price": "99", "quantity": "1030610"},
                {"price": "100", "quantity": "1000000"},
                {"price": "101", "quantity": "970590"},
                {"price": "102", "quantity": "942322"}
              ],
              "referencePrice": "94.6343616213",
              "projectionPrices": ["99.5", "100.5"],
              "bond": {
                "termSheet": {
                  "instrumentId": "EXCEL-PARITY-1",
                  "type": "FIXED",
                  "currency": "USD",
                  "faceValue": "100",
                  "issueDate": "2007-11-15",
                  "maturityDate": "2017-11-15",
                  "couponFrequency": "SEMI_ANNUAL",
                  "couponRates": [
                    {
                      "effectiveFrom": "2007-11-15",
                      "rate": "0.0575"
                    }
                  ],
                  "dayCount": "THIRTY_360_US",
                  "businessDayConvention": "UNADJUSTED",
                  "calendarId": "WEEKENDS",
                  "endOfMonth": false,
                  "stubRule": "NONE",
                  "redemptionPercent": "100",
                  "couponRounding": "NONE"
                },
                "settlementDate": "2008-02-15"
              },
              "synthetic": false
            }""";
}
