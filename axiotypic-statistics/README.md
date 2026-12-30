# axiotypic-statistics

Will hold the statistics that an app needs without a connection, with the same results as
[axiotypic-dotnet](https://github.com/axiotypic/axiotypic-dotnet). It has nothing to call yet. An
[issue](https://github.com/axiotypic/axiotypic-kotlin/issues/11) tracks the first methods.

## Probability distributions

The methods will take their probabilities and quantiles from
[Apache Commons Statistics](https://commons.apache.org/proper/commons-statistics/). A test compares it with the reference
values of axiotypic-dotnet, to a relative error of 1e-12. Version 1.3 is less accurate in these cases:

| Case | Accuracy |
| --- | --- |
| A parameter of 100,000 or more | A relative error of up to 1e-10 |
| Student's t with 1 degree of freedom near the median, and F with 1 and 1 or beta with 0.5 and 0.5 where a probability is close to 1 | An absolute error of up to 1e-9 in the values compared |
| Student's t with less than 1 degree of freedom, beyond about 1e154 | Wrong: a tail is zero, and a quantile stops there |
| The log density of an argument of 1e150 or more, or below 1e-300 | Often infinite |

The [decision to use it](https://github.com/axiotypic/axiotypic-kotlin/issues/6) has the full results.

## Size in an app

It adds nothing until it has methods that an app can call. Shrunk by themselves, the normal, Student's t, chi-squared,
F, gamma and beta distributions of Commons take about 26 KB of a download.

## License of Apache Commons

Apache Commons Statistics has the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). An app that includes
this library must also include that license, and the notices in the `META-INF/NOTICE` files of the Commons libraries.
